package ma.energytwin.forecast;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ForecastArchiveApiTest {
    private static final String PATH = "/api/v1/forecasts";
    private final ForecastHistory history = mock(ForecastHistory.class);
    private final FastApiForecastClient inference = mock(FastApiForecastClient.class);
    private final org.springframework.test.web.servlet.MockMvc mvc =
            MockMvcBuilders.standaloneSetup(new ForecastApi(inference, history, mock(ForecastExecution.class))).build();

    @Test
    void listExposesAnEmptyPageFromTheArchive() throws Exception {
        var meter = UUID.fromString("6d7b6ba8-5c2b-449e-999f-71d5a6c44f68");
        var from = Instant.parse("2026-12-20T00:00:00Z");
        var to = Instant.parse("2026-12-21T00:00:00Z");
        when(history.list(meter, from, to, 0, 12)).thenReturn(new ForecastHistory.Page(List.of(), 0, 12, 0, 0));

        mvc.perform(get(PATH).param("meter_id", meter.toString())
                        .param("from", from.toString()).param("to", to.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.forecasts").isEmpty())
                .andExpect(jsonPath("$.total_elements").value(0))
                .andExpect(jsonPath("$.total_pages").value(0));
    }

    @Test
    void listRejectsInvalidLimitsAndInvertedRanges() throws Exception {
        mvc.perform(get(PATH).param("size", "101")).andExpect(status().isBadRequest());
        mvc.perform(get(PATH).param("from", "2026-12-21T00:00:00Z").param("to", "2026-12-20T00:00:00Z"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(history);
    }

    @Test
    void detailReturns404ForAnUnknownRun() throws Exception {
        var id = UUID.fromString("11111111-2222-4333-8444-555555555555");
        when(history.find(id)).thenReturn(Optional.empty());
        mvc.perform(get(PATH + "/{id}", id)).andExpect(status().isNotFound());
    }

    @Test
    void comparisonReturnsAnEmptyListWhenThereAreNoMatchedObservations() throws Exception {
        when(history.compare(null, null, null)).thenReturn(List.of());
        mvc.perform(get(PATH + "/compare")).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void creationStaysUnavailablePendingModelValidation() throws Exception {
        mvc.perform(post(PATH)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("MODEL_NOT_INSTALLED"));
        verifyNoInteractions(history, inference);
    }
}
