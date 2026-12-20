package ma.energytwin.forecast;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/forecasts")
public class ForecastApi {
    private final FastApiForecastClient inference;

    ForecastApi(FastApiForecastClient inference) {
        this.inference = inference;
    }

    @GetMapping
    public Map<String, Object> list() {
        return Map.of("forecasts", List.of(), "status", "FOUNDATION_ONLY");
    }

    @GetMapping("/models")
    public List<FastApiForecastClient.Model> models() {
        return inference.models();
    }

    @PostMapping
    public ResponseEntity<Map<String, String>> predict() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of(
                "code", "MODEL_NOT_INSTALLED",
                "message", "Scientific model artifacts are not installed. No prediction was generated."));
    }
}
