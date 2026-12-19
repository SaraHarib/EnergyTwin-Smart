package ma.energytwin.forecast;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import java.util.Map;
@RestController @RequestMapping("/api/v1/forecasts") public class ForecastApi {
 @GetMapping public Map<String,Object> list(){return Map.of("forecasts",java.util.List.of(),"status","FOUNDATION_ONLY");}
 @PostMapping public ResponseEntity<Map<String,String>> predict(){return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
 .body(Map.of("code","MODEL_NOT_INSTALLED","message","Scientific model artifacts are not installed. No prediction was generated."));}
}
