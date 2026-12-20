package ma.energytwin.meter;

import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MeterServiceTest {
    @Test
    void validHourlyConsumptionIsAccepted() {
        MeterService.checkedObservation(Instant.parse("2026-12-20T10:00:00Z"), new BigDecimal("1.250000"));
    }

    @Test
    void nonHourlyTimestampIsRejected() {
        ResponseStatusException error = assertThrows(ResponseStatusException.class, () ->
            MeterService.checkedObservation(Instant.parse("2026-12-20T10:30:00Z"), BigDecimal.ONE));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
    }

    @Test
    void negativeConsumptionIsRejected() {
        assertThrows(ResponseStatusException.class, () ->
            MeterService.checkedObservation(Instant.parse("2026-12-20T10:00:00Z"), new BigDecimal("-0.5")));
    }

    @Test
    void invalidPageSizeIsRejected() {
        assertThrows(ResponseStatusException.class, () -> MeterService.pageRequest(0, 300, "createdAt"));
    }
}
