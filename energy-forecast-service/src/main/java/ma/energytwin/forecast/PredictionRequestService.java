package ma.energytwin.forecast;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class PredictionRequestService {

    private final JdbcClient jdbc;

    PredictionRequestService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public PredictionRequestApi.Prediction create(
            String key, PredictionRequestApi.Request request) {

        if (key == null || key.isBlank() || key.length() > 120
                || request == null || request.meterId() == null) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "meter_id and Idempotency-Key are required"
            );
        }

        Instant currentHour =
            Instant.now().truncatedTo(ChronoUnit.HOURS);

        Instant requested = request.forecastFor();

        Instant target = requested == null
            ? currentHour : requested;

        if (!target.equals(target.truncatedTo(ChronoUnit.HOURS))
                || target.isAfter(currentHour)) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Invalid forecast hour"
            );
        }

        UUID id = UUID.randomUUID();

        int inserted = jdbc.sql("""
            INSERT INTO prediction_requests
                (id, request_key, meter_id, requested_for,
                 forecast_for, historical)
            VALUES (:id, :key, :meter,
                    CAST(:requested AS timestamptz),
                    :target, :historical)
            ON CONFLICT (request_key) DO NOTHING
            """)
            .param("id", id)
            .param("key", key)
            .param("meter", request.meterId())
            .param("requested", requested == null ? null :
                requested.atOffset(ZoneOffset.UTC))
            .param("target", target.atOffset(ZoneOffset.UTC))
            .param("historical", target.isBefore(currentHour))
            .update();

        if (inserted == 1) {
            jdbc.sql("""
                INSERT INTO forecast_outbox
                    (event_id, request_id, event_type)
                VALUES (:eventId, :requestId, :eventType)
                """)
                .param("eventId", UUID.randomUUID())
                .param("requestId", id)
                .param("eventType", "forecast.requested.v1")
                .update();

            return get(id);
        }

        var existing = jdbc.sql("""
            SELECT id, meter_id, requested_for
            FROM prediction_requests
            WHERE request_key = :key
            """)
            .param("key", key)
            .query((rs, row) -> new Existing(
                rs.getObject("id", UUID.class),
                rs.getObject("meter_id", UUID.class),
                rs.getObject("requested_for", OffsetDateTime.class)
            ))
            .single();

        Instant originalTarget = existing.requestedFor() == null
            ? null : existing.requestedFor().toInstant();

        if (!existing.meterId().equals(request.meterId())
                || !Objects.equals(originalTarget, requested)) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Idempotency-Key already used"
            );
        }

        return get(existing.id());
    }

    public PredictionRequestApi.Prediction get(UUID id) {

        return jdbc.sql("""
            SELECT id, status, forecast_for, historical,
                   predicted_kwh, error_code
            FROM prediction_requests
            WHERE id = :id
            """)
            .param("id", id)
            .query((rs, row) -> {

                var value = rs.getBigDecimal("predicted_kwh");

                return new PredictionRequestApi.Prediction(
                    rs.getObject("id", UUID.class),
                    rs.getString("status"),
                    rs.getObject("forecast_for",
                        OffsetDateTime.class).toInstant(),
                    rs.getBoolean("historical"),
                    value == null ? null :
                        new PredictionRequestApi.Result(value, "kWh"),
                    rs.getString("error_code")
                );
            })
            .optional()
            .orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND,
                "Prediction request not found"
            ));
    }

    private record Existing(
        UUID id,
        UUID meterId,
        OffsetDateTime requestedFor
    ) {}
}