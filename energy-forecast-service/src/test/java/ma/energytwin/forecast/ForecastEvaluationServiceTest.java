package ma.energytwin.forecast;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ForecastEvaluationServiceTest {
    private final ForecastEvaluationRepository repository = mock(ForecastEvaluationRepository.class);
    private final MeterActualObservationClient meter = mock(MeterActualObservationClient.class);
    private final ForecastEvaluationService service = new ForecastEvaluationService(repository, meter);

    private static final UUID METER = UUID.fromString("ca48c3f3-dd4f-4ce8-8890-525d3f007a5c");
    private static final Instant HOUR = Instant.parse("2009-12-01T14:00:00Z");
    private static final ForecastEvaluationRepository.Pending RUN = new ForecastEvaluationRepository.Pending(
            UUID.fromString("781ed357-f171-4637-bfdc-b2ab27e845ef"), METER, HOUR);

    @Test
    void archivesAvailableTargetHour() {
        var actual = new MeterActualObservationClient.Actual(UUID.randomUUID(), METER, HOUR, new BigDecimal("0.665000"));
        when(repository.pending(50, 0)).thenReturn(List.of(RUN));
        when(meter.observationAt(METER, HOUR)).thenReturn(Optional.of(actual));

        service.refreshPending();

        verify(repository).insertOnce(RUN, actual);
    }

    @Test
    void doesNotInventMissingTargetHour() {
        when(repository.pending(50, 0)).thenReturn(List.of(RUN));
        when(meter.observationAt(METER, HOUR)).thenReturn(Optional.empty());

        service.refreshPending();

        verify(repository, never()).insertOnce(any(), any());
    }

    @Test
    void retriesAfterMeterIsUnavailable() {
        var actual = new MeterActualObservationClient.Actual(UUID.randomUUID(), METER, HOUR, new BigDecimal("0.665000"));
        when(repository.pending(50, 0)).thenReturn(List.of(RUN));
        when(meter.observationAt(METER, HOUR))
                .thenThrow(new IllegalStateException("unavailable"))
                .thenReturn(Optional.of(actual));

        service.refreshPending();
        service.refreshPending();

        verify(repository).insertOnce(RUN, actual);
    }
}
