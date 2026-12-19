package ma.energytwin.threshold;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
@RestController @RequestMapping("/api/v1/alerts") public class ThresholdApi {
 @GetMapping public Map<String,Object> list(){return Map.of("alerts",java.util.List.of(),"status","FOUNDATION_ONLY");}
}
