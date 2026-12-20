package ma.energytwin.meter;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class MeterCsvImportServiceTest {
    private MeterRepository meters;
    private ObservationRepository observations;
    private MeterCsvImportService service;
    private Meter meter;

    @BeforeEach
    void setUp() {
        meters = mock(MeterRepository.class);
        observations = mock(ObservationRepository.class);
        service = new MeterCsvImportService(meters, observations);
        meter = new Meter("demo-001", "Example house");
        when(meters.findById(meter.getId())).thenReturn(Optional.of(meter));
    }

    @Test
    void previewDoesNotWriteAndKeepsOriginalLineNumbers() {
        var report = service.importFile(meter.getId(), csv(
            "interval_start_utc,consumption_kwh,source_name\n" +
            "2026-12-20T10:00:00Z,0.800000,uci\n" +
            "2026-12-20T11:00:00Z,-1,uci\n" +
            "2026-12-20T10:00:00Z,0.800000,uci\n"), true);
        assertEquals(3, report.processed());
        assertEquals(1, report.ready());
        assertEquals(1, report.skipped());
        assertEquals(1, report.rejected());
        assertEquals(0, report.created());
        assertEquals(3, report.rows().get(1).lineNumber());
        verify(observations, never()).saveAllAndFlush(any());
    }

    @Test
    void confirmationInsertsValidRowsOnly() {
        var report = service.importFile(meter.getId(), csv(
            "interval_start_utc,consumption_kwh,source_name\n" +
            "2026-12-20T10:00:00Z,0.8,csv\n" +
            "2026-12-20T10:30:00Z,0.5,csv\n"), false);
        assertEquals(1, report.created());
        assertEquals(1, report.rejected());
        assertEquals(0, report.ready());
        assertEquals("CREATED", report.rows().get(0).status());
        verify(observations, times(1)).saveAllAndFlush(any());
    }

    @Test
    void alreadyExistingHourIsSkipped() {
        when(observations.existsByMeter_IdAndIntervalStartUtc(eq(meter.getId()),
            eq(Instant.parse("2026-12-20T10:00:00Z")))).thenReturn(true);
        var report = service.importFile(meter.getId(), csv(
            "interval_start_utc,consumption_kwh,source_name\n" +
            "2026-12-20T10:00:00Z,0.8,csv\n"), false);
        assertEquals(1, report.skipped());
        assertEquals(0, report.created());
        verify(observations, never()).saveAllAndFlush(any());
    }

    @Test
    void invalidHeaderFailsWithoutWriting() {
        var error = assertThrows(ResponseStatusException.class, () ->
            service.importFile(meter.getId(), csv("timestamp,kwh\n2026-12-20,1\n"), false));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verify(observations, never()).saveAllAndFlush(any());
    }

    @Test
    void moreThanThousandRowsFailsBeforeWriting() {
        StringBuilder text = new StringBuilder("interval_start_utc,consumption_kwh,source_name\n");
        for (int i = 0; i < 1001; i++) {
            text.append("2026-12-20T10:00:00Z,0.8,csv\n");
        }
        var error = assertThrows(ResponseStatusException.class, () ->
            service.importFile(meter.getId(), csv(text.toString()), false));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verify(observations, never()).saveAllAndFlush(any());
    }

    @Test
    void quotedCsvFieldParsesCorrectlyButMalformedQuotesAreRejected() {
        assertEquals("0.80", MeterCsvImportService.parseLine("\"2026-12-20T10:00:00Z\",\"0.80\",csv").get(1));
        assertThrows(IllegalArgumentException.class,
            () -> MeterCsvImportService.parseLine("\"bad,0.8,csv"));
    }

    @Test
    void unknownMeterReturns404() {
        when(meters.findById(meter.getId())).thenReturn(Optional.empty());
        var error = assertThrows(ResponseStatusException.class, () ->
            service.importFile(meter.getId(), csv(
                "interval_start_utc,consumption_kwh,source_name\n2026-12-20T10:00:00Z,0.8,csv\n"), false));
        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
    }

    private static MockMultipartFile csv(String text) {
        return new MockMultipartFile("file", "observations.csv", "text/csv",
            text.getBytes(StandardCharsets.UTF_8));
    }
}
