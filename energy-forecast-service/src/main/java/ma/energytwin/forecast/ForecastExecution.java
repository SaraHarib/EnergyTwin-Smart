package ma.energytwin.forecast;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@Service
class ForecastExecution {
    private static final String BASELINE = "persistence-v1";
    private static final String BASELINE_VERSION = "1.0.0";
    private final FastApiForecastClient inference;
    private final MeterObservationsClient meters;
    private final ForecastHistory history;
    private final JdbcClient jdbc;
    private final boolean executionEnabled;

    ForecastExecution(FastApiForecastClient inference, MeterObservationsClient meters, ForecastHistory history,
                      JdbcClient jdbc, @Value("${FORECAST_EXECUTION_ENABLED:false}") boolean executionEnabled) {
        this.inference = inference;
        this.meters = meters;
        this.history = history;
        this.jdbc = jdbc;
        this.executionEnabled = executionEnabled;
    }

    boolean ready() {
        return executionEnabled && readyFor(inference.models());
    }

    boolean readyFor(List<FastApiForecastClient.Model> models) {
        if (!executionEnabled) return false;
        var readyModels = models.stream().filter(ForecastExecution::usable)
                .map(FastApiForecastClient.Model::id).collect(Collectors.toSet());
        return readyModels.containsAll(List.of("lstm-v4", "attention-lstm-v4"));
    }

    Outcome run(Request request) {
        validate(request);
        var previous = history.findByRequestKey(request.requestKey());
        if (previous.isPresent()) return replay(request, previous.get());
        var model = profile(request.modelId());
        var observations = "global-lightgbm-v5".equals(model.id())
                ? meters.globalHistory(request.meterId(), request.forecastFor())
                : meters.previousHours(request.meterId(), request.forecastFor(), model.lookback());
        var input = observations.stream().map(row -> row.consumptionKwh().doubleValue()).toList();
        var started = System.nanoTime();
        BigDecimal prediction = null;
        String failure = null;
        try {
            var response = "global-lightgbm-v5".equals(model.id())
                    ? inference.predict(request.modelId(), request.forecastFor(), input,
                            observations.getFirst().intervalStartUtc())
                    : inference.predict(request.modelId(), request.forecastFor(), input);
            if (model.id().equals(response.modelId()) && model.version().equals(response.modelVersion())
                    && request.forecastFor().equals(response.forecastFor()) && response.predictionKwh() != null
                    && Double.isFinite(response.predictionKwh()) && response.predictionKwh() >= 0 && response.predictionKwh() < 99_999_999.999999
                    && (!BASELINE.equals(model.id()) || BigDecimal.valueOf(response.predictionKwh())
                    .compareTo(observations.getFirst().consumptionKwh()) == 0)) {
                prediction = BigDecimal.valueOf(response.predictionKwh());
            } else {
                failure = "INVALID_INFERENCE_RESPONSE";
            }
        } catch (ResponseStatusException | RestClientException error) {
            failure = "AI_INFERENCE_FAILED";
        }

        long latency = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        var inserted = jdbc.sql("""
                INSERT INTO forecast_runs (request_key, meter_id, model_id, model_version, forecast_for,
                      window_start, window_end, input_hash, status, predicted_kwh, latency_ms, error_code)
                VALUES (:key, :meter, :model, :version, :target, :start, :target, :hash,
                        :status, :prediction, :latency, :error)
                ON CONFLICT (request_key) DO NOTHING RETURNING id
                """)
                .param("key", request.requestKey()).param("meter", request.meterId())
                .param("model", request.modelId()).param("version", model.version())
                .param("target", request.forecastFor().atOffset(ZoneOffset.UTC))
                .param("start", observations.getFirst().intervalStartUtc().atOffset(ZoneOffset.UTC))
                .param("hash", inputHash(observations)).param("status", failure == null ? "SUCCEEDED" : "FAILED")
                .param("prediction", prediction).param("latency", latency).param("error", failure)
                .query(UUID.class).optional();
        if (inserted.isPresent()) return new Outcome(history.find(inserted.get()).orElseThrow(), true);
        return replay(request, history.findByRequestKey(request.requestKey()).orElseThrow());
    }

    private static void validate(Request request) {
        if (request == null || request.meterId() == null || request.modelId() == null || request.modelId().isBlank()
                || request.requestKey() == null || request.requestKey().isBlank() || request.requestKey().length() > 120
                || request.forecastFor() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "meter_id, model_id, forecast_for and request_key are required");
        }
        Instant target = request.forecastFor();
        if (!target.equals(target.truncatedTo(ChronoUnit.HOURS)) || target.isAfter(Instant.now())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "forecast_for must be an hourly UTC boundary that has started");
        }
    }

    private static Outcome replay(Request request, ForecastHistory.Run run) {
        if (!request.meterId().equals(run.meterId()) || !request.modelId().equals(run.modelId())
                || !request.forecastFor().equals(run.forecastFor())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "request_key already belongs to a different forecast");
        }
        return new Outcome(run, false);
    }

    private FastApiForecastClient.Model profile(String id) {
        if (BASELINE.equals(id)) return new FastApiForecastClient.Model(id, true, BASELINE_VERSION, 1, null);
        return inference.models().stream().filter(model -> id.equals(model.id()))
                .filter(ForecastExecution::usable).findFirst().orElseThrow(() ->
                        new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The requested forecasting pipeline is unavailable"));
    }

    private static boolean usable(FastApiForecastClient.Model model) {
        return model.available() && model.version() != null && !model.version().isBlank() && model.version().length() <= 50
                && model.lookback() != null
                && (List.of(12, 24, 48, 72).contains(model.lookback())
                    || ("global-lightgbm-v5".equals(model.id()) && model.lookback() == 1872));
    }

    private static String inputHash(List<MeterObservationsClient.Observation> observations) {
        String input = observations.stream().map(reading -> "%s|%s|%s|%s".formatted(reading.id(), reading.meterId(),
                reading.intervalStartUtc(), reading.consumptionKwh().stripTrailingZeros().toPlainString()))
                .collect(Collectors.joining("\n"));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    record Request(@JsonProperty("meter_id") UUID meterId, @JsonProperty("model_id") String modelId,
                   @JsonProperty("forecast_for") Instant forecastFor, @JsonProperty("request_key") String requestKey) {}

    record Outcome(ForecastHistory.Run run, boolean created) {}
}
