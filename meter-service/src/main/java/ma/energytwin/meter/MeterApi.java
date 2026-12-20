package ma.energytwin.meter;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
@RestController @RequestMapping("/api/v1/meters") public class MeterApi {
 @GetMapping public Map<String,Object> list(){return Map.of("meters",java.util.List.of(),"status","FOUNDATION_ONLY");}
}
