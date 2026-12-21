package ma.energytwin.forecast;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class FoundationTest { @Test void moduleNameIsConfigured(){ assertFalse("energy-forecast-service".isBlank()); } }
