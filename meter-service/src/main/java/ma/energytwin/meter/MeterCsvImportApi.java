package ma.energytwin.meter;

import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** A distinct controller keeps the validated Phase 3 API untouched. */
@RestController
@RequestMapping("/api/v1/meters/{meterId}/observations/import")
public class MeterCsvImportApi {
    private final MeterCsvImportService service;

    public MeterCsvImportApi(MeterCsvImportService service) {
        this.service = service;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public MeterCsvImportService.ImportReport importCsv(
            @PathVariable UUID meterId,
            @RequestParam("file") MultipartFile file,
            @RequestParam(defaultValue = "true") boolean dryRun) {
        return service.importFile(meterId, file, dryRun);
    }
}
