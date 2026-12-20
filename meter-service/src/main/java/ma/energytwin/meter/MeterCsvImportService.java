package ma.energytwin.meter;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/** Import of already-normalized, hourly UTC readings. Never fabricates missing values. */
@Service
public class MeterCsvImportService {
    static final int MAX_BYTES = 1_048_576;
    static final int MAX_ROWS = 1_000;
    private static final List<String> REQUIRED_HEADER =
        List.of("interval_start_utc", "consumption_kwh", "source_name");

    private final MeterRepository meters;
    private final ObservationRepository observations;

    public MeterCsvImportService(MeterRepository meters, ObservationRepository observations) {
        this.meters = meters;
        this.observations = observations;
    }

    public record RowResult(int lineNumber, String status, String detail) {}
    public record ImportReport(UUID meterId, boolean dryRun, int processed, int created,
                               int ready, int skipped, int rejected, List<RowResult> rows) {}

    @Transactional
    public ImportReport importFile(UUID meterId, MultipartFile file, boolean dryRun) {
        Meter meter = meters.findById(meterId).orElseThrow(() ->
            new ResponseStatusException(HttpStatus.NOT_FOUND, "Meter not found"));
        if (file == null || file.isEmpty()) {
            throw badRequest("A nonempty UTF-8 CSV file is required");
        }
        if (file.getSize() > MAX_BYTES) {
            throw badRequest("CSV exceeds the 1 MiB size limit");
        }

        final byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            throw badRequest("Cannot read uploaded CSV");
        }
        if (bytes.length > MAX_BYTES) {
            throw badRequest("CSV exceeds the 1 MiB size limit");
        }
        String contents = decodeUtf8(bytes);
        if (contents.startsWith("\uFEFF")) {
            contents = contents.substring(1);
        }
        contents = contents.replace("\r\n", "\n");
        if (contents.indexOf('\r') >= 0 || contents.indexOf('\0') >= 0) {
            throw badRequest("CSV contains unsupported control characters");
        }

        String[] lines = contents.split("\n", -1);
        List<String> header;
        try {
            header = parseLine(lines[0]);
        } catch (IllegalArgumentException ex) {
            throw badRequest("Invalid CSV header");
        }
        if (!header.equals(REQUIRED_HEADER)) {
            throw badRequest("CSV header must be: interval_start_utc,consumption_kwh,source_name");
        }

        List<RowResult> results = new ArrayList<>();
        List<Observation> insertions = new ArrayList<>();
        Set<Instant> seen = new HashSet<>();
        int processed = 0;
        int skipped = 0;
        int rejected = 0;

        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            if (line.isBlank()) {
                continue;
            }
            processed++;
            if (processed > MAX_ROWS) {
                // Throw before saveAllAndFlush: oversized imports never write any data.
                throw badRequest("CSV exceeds the 1000 data-row limit");
            }
            int lineNumber = i + 1;
            try {
                List<String> values = parseLine(line);
                if (values.size() != 3) {
                    throw new IllegalArgumentException("Expected exactly 3 CSV columns");
                }
                String timestamp = values.get(0).trim();
                if (!timestamp.endsWith("Z")) {
                    throw new IllegalArgumentException("Timestamp must use ISO-8601 UTC ending in Z");
                }
                Instant start;
                BigDecimal kwh;
                try {
                    start = Instant.parse(timestamp);
                } catch (RuntimeException ex) {
                    throw new IllegalArgumentException("Invalid UTC timestamp");
                }
                String energy = values.get(1).trim();
                if (!energy.matches("[0-9]+(\\.[0-9]{1,6})?")) {
                    throw new IllegalArgumentException("Consumption must be nonnegative decimal kWh (up to 6 decimals)");
                }
                try {
                    kwh = new BigDecimal(energy);
                    MeterService.checkedObservation(start, kwh);
                } catch (RuntimeException ex) {
                    throw new IllegalArgumentException("Invalid hour start or consumption_kwh range");
                }
                String source;
                try {
                    source = MeterService.checkedText(values.get(2), 80, "source_name");
                } catch (RuntimeException ex) {
                    throw new IllegalArgumentException("source_name is required (max 80 characters)");
                }
                if (!source.matches("[A-Za-z0-9_.-]+")) {
                    throw new IllegalArgumentException("source_name may contain only letters, digits, _, . and -");
                }

                if (!seen.add(start)) {
                    skipped++;
                    results.add(new RowResult(lineNumber, "SKIPPED", "Duplicate hour within this CSV"));
                } else if (observations.existsByMeter_IdAndIntervalStartUtc(meterId, start)) {
                    skipped++;
                    results.add(new RowResult(lineNumber, "SKIPPED", "Observation already exists for meter/hour"));
                } else {
                    insertions.add(new Observation(meter, start, kwh, source));
                    results.add(new RowResult(lineNumber, dryRun ? "READY" : "CREATED", "Valid hourly reading"));
                }
            } catch (IllegalArgumentException ex) {
                rejected++;
                results.add(new RowResult(lineNumber, "REJECTED", ex.getMessage()));
            }
        }
        if (processed == 0) {
            throw badRequest("CSV contains no data rows");
        }
        if (!dryRun && !insertions.isEmpty()) {
            // Unique (meter_id, interval_start_utc) in V2 protects concurrent import races.
            // A concurrent conflict rolls the entire request back (HTTP 409 via MeterErrorAdvice).
            observations.saveAllAndFlush(insertions);
        }
        return new ImportReport(meterId, dryRun, processed, dryRun ? 0 : insertions.size(),
            dryRun ? insertions.size() : 0, skipped, rejected, List.copyOf(results));
    }

    private static String decodeUtf8(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException ex) {
            throw badRequest("CSV must be valid UTF-8");
        }
    }

    /** Single physical line of RFC-4180-style CSV. Quoted commas and double quotes work;
     *  embedded newlines in quoted fields are intentionally unsupported. */
    static List<String> parseLine(String line) {
        List<String> values = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        boolean afterClosingQuote = false;
        for (int i = 0; i < line.length(); i++) {
            char character = line.charAt(i);
            if (inQuotes) {
                if (character == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        current.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                        afterClosingQuote = true;
                    }
                } else {
                    current.append(character);
                }
            } else if (character == ',') {
                values.add(current.toString());
                current.setLength(0);
                afterClosingQuote = false;
            } else if (character == '"' && current.isEmpty() && !afterClosingQuote) {
                inQuotes = true;
            } else if (character == '"' || afterClosingQuote) {
                throw new IllegalArgumentException("Invalid CSV quotation");
            } else {
                current.append(character);
            }
        }
        if (inQuotes) {
            throw new IllegalArgumentException("Unclosed CSV quotation");
        }
        values.add(current.toString());
        return values;
    }

    private static ResponseStatusException badRequest(String detail) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, detail);
    }
}
