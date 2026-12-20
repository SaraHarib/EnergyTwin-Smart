package ma.energytwin.threshold;

import java.net.SocketTimeoutException;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.*;
import org.springframework.test.web.client.*;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class ForecastClientTest {
    @ParameterizedTest
    @ValueSource(strings={"404","503","timeout","bad-json","wrong-id","failed","missing-meter","future-issued",
                          "missing-issued","off-hour","negative","missing-version","precision"})
    void rejectsInvalidOrUnavailableForecast(String scenario) {
        UUID id = UUID.randomUUID();
        var builder = RestClient.builder().baseUrl("http://forecast.test");
        var server = MockRestServiceServer.bindTo(builder).build();
        var client = new ForecastClient(builder.build());
        var response = server.expect(requestTo("http://forecast.test/api/v1/forecasts/" + id));
        int expected = 422;
        switch (scenario) {
            case "404","503" -> {
                expected = Integer.parseInt(scenario);
                response.andRespond(withStatus(HttpStatus.valueOf(expected)));
            }
            case "timeout" -> {
                expected = 503;
                response.andRespond(withException(new SocketTimeoutException()));
            }
            case "bad-json" -> {
                expected = 502;
                response.andRespond(withSuccess("{", MediaType.APPLICATION_JSON));
            }
            default -> {
                String json = """
                    {"id":"%s","meter_id":"%s","status":"SUCCEEDED","issued_at":"2020-01-01T00:00:00Z",
                     "forecast_for":"2020-01-01T01:00:00Z","predicted_kwh":2,"model_id":"test","model_version":"v1"}
                    """.formatted(id, UUID.randomUUID());
                json = switch (scenario) {
                    case "wrong-id" -> json.replace(id.toString(), UUID.randomUUID().toString());
                    case "missing-meter" -> json.replace("meter_id","absent");
                    case "failed" -> json.replace("SUCCEEDED","FAILED");
                    case "future-issued" -> json.replace("2020-01-01T00","2100-01-01T00");
                    case "missing-issued" -> json.replace("issued_at","absent");
                    case "off-hour" -> json.replace("01:00:00","01:01:00");
                    case "negative" -> json.replace(":2,",":-1,");
                    case "precision" -> json.replace(":2,",":0.0000001,");
                    case "missing-version" -> json.replace("model_version","absent");
                    default -> throw new AssertionError(scenario);
                };
                if (scenario.equals("missing-meter") || scenario.equals("wrong-id")) expected = 502;
                response.andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
            }
        }
        assertEquals(expected, assertThrows(ResponseStatusException.class, () -> client.fetch(id)).getStatusCode().value());
        server.verify();
    }
}
