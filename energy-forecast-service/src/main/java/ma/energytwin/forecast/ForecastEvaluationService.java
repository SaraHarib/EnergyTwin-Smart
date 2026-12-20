package ma.energytwin.forecast;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Retry missing ground-truth readings without blocking forecast creation. */
@Service
class ForecastEvaluationService {
    private static final Logger LOG = LoggerFactory.getLogger(ForecastEvaluationService.class);
    private static final int BATCH_SIZE = 50;
    private final ForecastEvaluationRepository repository;
    private final MeterActualObservationClient meter;
    private int offset;

    ForecastEvaluationService(ForecastEvaluationRepository repository, MeterActualObservationClient meter) {
        this.repository = repository;
        this.meter = meter;
    }

    @Scheduled(fixedDelayString = "${FORECAST_EVALUATION_INTERVAL_MS:15000}",
               initialDelayString = "${FORECAST_EVALUATION_INITIAL_DELAY_MS:5000}")
    void refreshPending() {
        List<ForecastEvaluationRepository.Pending> pending = repository.pending(BATCH_SIZE, offset);
        if (pending.isEmpty() && offset != 0) {
            offset = 0;
            pending = repository.pending(BATCH_SIZE, offset);
        }
        for (var run : pending) {
            try {
                meter.observationAt(run.meterId(), run.forecastFor()).ifPresent(actual -> {
                    if (repository.insertOnce(run, actual)) {
                        LOG.info("Forecast evaluation archived for run {}", run.id());
                    }
                });
            } catch (RuntimeException error) {
                // One late/unreachable/invalid observation must not block other forecasts.
                LOG.warn("Forecast evaluation postponed for run {}: {}", run.id(), error.toString());
            }
        }
        offset = pending.size() == BATCH_SIZE ? offset + BATCH_SIZE : 0;
    }
}
