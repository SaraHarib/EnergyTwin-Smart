package ma.energytwin.meter;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Focused regression tests for real Meter/CSV validation and error paths. */
class MeterCoverageEdgeCasesTest {
    private static final String HEADER = "interval_start_utc,consumption_kwh,source_name\n";
    private MeterRepository meters;
    private ObservationRepository observations;
    private MeterCsvImportService importer;
    private Meter meter;

    @BeforeEach
    void setUp() {
        meters = mock(MeterRepository.class);
        observations = mock(ObservationRepository.class);
        importer = new MeterCsvImportService(meters, observations);
        meter = new Meter("edge-case-meter", "Edge case test meter");
        when(meters.findById(meter.getId())).thenReturn(Optional.of(meter));
    }

    @Test
    void validationRejectsNullOverprecisionAndBadPageBounds() {
        Instant hour = Instant.parse("2026-12-19T10:00:00Z");
        assertBadRequest(() -> MeterService.checkedObservation(null, BigDecimal.ONE));
        assertBadRequest(() -> MeterService.checkedObservation(hour, null));
        assertBadRequest(() -> MeterService.checkedObservation(hour, new BigDecimal("1.1234567")));
        assertBadRequest(() -> MeterService.checkedObservation(hour, new BigDecimal("123456789")));
        assertBadRequest(() -> MeterService.checkedText(null, 10, "name"));
        assertBadRequest(() -> MeterService.checkedText("   ", 10, "name"));
        assertBadRequest(() -> MeterService.checkedText("too-long-for-limit", 10, "name"));
        assertEquals("trimmed", MeterService.checkedText("  trimmed  ", 10, "name"));
        assertBadRequest(() -> MeterService.pageRequest(-1, 10, "createdAt"));
        assertBadRequest(() -> MeterService.pageRequest(0, 0, "createdAt"));
        assertBadRequest(() -> MeterService.pageRequest(0, 201, "createdAt"));
        assertEquals(10, MeterService.pageRequest(0, 10, "createdAt").getPageSize());
    }

    @Test
    void utf8BomWindowsLineEndingsAndQuotedFieldsWorkInPreview() {
        String body = "\uFEFF" + HEADER.replace("\n", "\r\n")
            + "\"2026-12-19T09:00:00Z\",\"0.500000\",\"grid.meter-1\"\r\n";
        var report = importer.importFile(meter.getId(), csv(body), true);
        assertEquals(1, report.processed());
        assertEquals(1, report.ready());
        assertEquals(0, report.created());
        assertEquals("READY", report.rows().get(0).status());
        assertEquals(List.of("a,b", "x\"y", "z"),
            MeterCsvImportService.parseLine("\"a,b\",\"x\"\"y\",z"));
        verify(observations, never()).saveAllAndFlush(any());
    }

    @Test
    void emptyCsvAndHeaderOnlyAreRejectedWithoutWrites() {
        assertBadRequest(() -> importer.importFile(meter.getId(), csv(""), false));
        assertBadRequest(() -> importer.importFile(meter.getId(), csv(HEADER), false));
        verify(observations, never()).saveAllAndFlush(any());
    }

    @Test
    void invalidUtf8UnsupportedControlsAndOversizeAreRejected() {
        var badUtf8 = new MockMultipartFile("file", "invalid.csv", "text/csv",
            new byte[] {(byte) 0xC3, (byte) 0x28});
        assertBadRequest(() -> importer.importFile(meter.getId(), badUtf8, true));
        assertBadRequest(() -> importer.importFile(meter.getId(), csv(HEADER + "bad\rline"), true));
        assertBadRequest(() -> importer.importFile(meter.getId(), csv(HEADER + "bad\u0000line"), true));
        byte[] oversized = new byte[MeterCsvImportService.MAX_BYTES + 1];
        var largeFile = new MockMultipartFile("file", "large.csv", "text/csv", oversized);
        assertBadRequest(() -> importer.importFile(meter.getId(), largeFile, false));
        verify(observations, never()).saveAllAndFlush(any());
    }

    @Test
    void unreadableUploadAndMisreportedSizeAreRejected() throws Exception {
        MultipartFile unreadable = mock(MultipartFile.class);
        when(unreadable.isEmpty()).thenReturn(false);
        when(unreadable.getSize()).thenReturn(10L);
        when(unreadable.getBytes()).thenThrow(new IOException("simulated read failure"));
        assertBadRequest(() -> importer.importFile(meter.getId(), unreadable, true));

        MultipartFile misreported = mock(MultipartFile.class);
        when(misreported.isEmpty()).thenReturn(false);
        when(misreported.getSize()).thenReturn(1L);
        when(misreported.getBytes()).thenReturn(new byte[MeterCsvImportService.MAX_BYTES + 1]);
        assertBadRequest(() -> importer.importFile(meter.getId(), misreported, true));
        verify(observations, never()).saveAllAndFlush(any());
    }

    @Test
    void invalidTimestampConsumptionSourceAndColumnsAreRejectedPerRow() {
        String body = HEADER
            + "bad,0.1,source\n"
            + "2026-99-19T10:00:00Z,0.1,source\n"
            + "2026-12-19T10:00:00Z,-2,source\n"
            + "2026-12-19T11:00:00Z,123456789,source\n"
            + "2026-12-19T12:30:00Z,0.2,source\n"
            + "2026-12-19T13:00:00Z,1.1234567,source\n"
            + "2026-12-19T14:00:00Z,0.2, \n"
            + "2026-12-19T15:00:00Z,0.2,bad source\n"
            + "2026-12-19T16:00:00Z,0.2\n"
            + "\"unclosed,0.2,source\n";
        var report = importer.importFile(meter.getId(), csv(body), false);
        assertEquals(10, report.processed());
        assertEquals(10, report.rejected());
        assertEquals(0, report.created());
        assertTrue(report.rows().stream().allMatch(r -> "REJECTED".equals(r.status())));
        verify(observations, never()).saveAllAndFlush(any());
    }

    @Test
    void malformedCsvQuotingAndHeaderAreRejected() {
        assertThrows(IllegalArgumentException.class,
            () -> MeterCsvImportService.parseLine("ab\"cd,x,y"));
        assertThrows(IllegalArgumentException.class,
            () -> MeterCsvImportService.parseLine("\"x\"suffix,y,z"));
        assertBadRequest(() -> importer.importFile(meter.getId(), csv("\"unterminated\n"), true));
    }

    @Test
    void meterServiceRejectsDuplicateAndCrossMeterObservationAndBadRange() {
        MeterService service = new MeterService(meters, observations);
        Meter other = new Meter("other-meter", "Other meter");
        Instant hour = Instant.parse("2026-12-19T10:00:00Z");
        when(meters.findByExternalId("duplicate-meter")).thenReturn(Optional.of(meter));
        assertStatus(HttpStatus.CONFLICT, () -> service.createMeter("duplicate-meter", "Existing"));
        when(observations.existsByMeter_IdAndIntervalStartUtc(meter.getId(), hour)).thenReturn(true);
        assertStatus(HttpStatus.CONFLICT,
            () -> service.addObservation(meter.getId(), hour, BigDecimal.ONE, "test"));

        Observation foreign = new Observation(other, hour, BigDecimal.ONE, "test");
        when(observations.findById(foreign.getId())).thenReturn(Optional.of(foreign));
        assertStatus(HttpStatus.NOT_FOUND,
            () -> service.getObservation(meter.getId(), foreign.getId()));
        assertStatus(HttpStatus.NOT_FOUND,
            () -> service.getObservation(meter.getId(), UUID.randomUUID()));
        assertBadRequest(() -> service.listObservations(meter.getId(), hour, hour, 0, 10));
        assertBadRequest(() -> service.listObservations(meter.getId(), hour.plusSeconds(3600), hour, 0, 10));
    }

    @Test
    void errorAdviceReturnsAppropriateProblemDetails() {
        MeterErrorAdvice advice = new MeterErrorAdvice();
        var duplicate = advice.conflict(new DataIntegrityViolationException("duplicate"));
        assertEquals(HttpStatus.CONFLICT, duplicate.getStatusCode());
        assertNotNull(duplicate.getBody());
        assertEquals(409, duplicate.getBody().getStatus());

        var invalid = advice.invalidJson(mock(HttpMessageNotReadableException.class));
        assertEquals(HttpStatus.BAD_REQUEST, invalid.getStatusCode());
        assertNotNull(invalid.getBody());
        assertEquals(400, invalid.getBody().getStatus());
    }

    private static MockMultipartFile csv(String text) {
        return new MockMultipartFile("file", "meter.csv", "text/csv", text.getBytes(StandardCharsets.UTF_8));
    }

    private static void assertBadRequest(org.junit.jupiter.api.function.Executable action) {
        assertStatus(HttpStatus.BAD_REQUEST, action);
    }

    private static void assertStatus(HttpStatus expected, org.junit.jupiter.api.function.Executable action) {
        ResponseStatusException error = assertThrows(ResponseStatusException.class, action);
        assertEquals(expected, error.getStatusCode());
    }
}
