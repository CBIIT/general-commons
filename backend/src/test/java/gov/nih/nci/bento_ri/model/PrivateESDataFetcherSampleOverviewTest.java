package gov.nih.nci.bento_ri.model;
import gov.nih.nci.bento.model.ConfigurationDAO;
import gov.nih.nci.bento.service.ESService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.opensearch.client.Request;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
/**
 * Unit tests for the race filter and sort on sampleOverview.
 * The OpenSearch query is built for real; the search response is stubbed.
 */
class PrivateESDataFetcherSampleOverviewTest {
    private PrivateESDataFetcher fetcher;
    private ArgumentCaptor<Map<String, Object>> queryCaptor;
    @BeforeEach
    void setUp() throws Exception {
        ConfigurationDAO config = mock(ConfigurationDAO.class);
        ESService esService = spy(new ESService(config));
        fetcher = new PrivateESDataFetcher(esService, mock(MemgraphDataFetcher.class));
        ArgumentCaptor<Request> requestCaptor = ArgumentCaptor.forClass(Request.class);
        queryCaptor = ArgumentCaptor.forClass(Map.class);
        doReturn(List.of()).when(esService).collectPage(
                requestCaptor.capture(),
                queryCaptor.capture(),
                any(String[][].class),
                anyInt(),
                anyInt()
        );
    }
    // A race selection is a terms filter on the sample index field race.
    @Test
    void shouldPassRaceFilter() throws Exception {
        Map<String, Object> params = createBaseParams();
        params.put("race", List.of("White", "Asian"));
        fetcher.sampleOverview(params);
        assertTrue(hasTermsFilter(queryCaptor.getValue(), "race", List.of("White", "Asian")));
    }
    // A races selection is a terms filter on the sample index field races.
    @Test
    void shouldPassRacesFilter() throws Exception {
        Map<String, Object> params = createBaseParams();
        params.put("races", List.of("White", "Asian"));
        fetcher.sampleOverview(params);
        assertTrue(hasTermsFilter(queryCaptor.getValue(), "races", List.of("White", "Asian")));
    }
    // order_by race sorts on the sample index field race.
    // Requires Map.entry("race", "race") in sampleOverview's sortFieldMapping.
    @Test
    void shouldSortRaceByRaceField() throws Exception {
        Map<String, Object> params = createBaseParams();
        params.put("order_by", "race");
        params.put("sort_direction", "ASC");
        fetcher.sampleOverview(params);
        assertEquals(Map.of("race", "asc"), queryCaptor.getValue().get("sort"));
    }
    private Map<String, Object> createBaseParams() {
        Map<String, Object> params = new HashMap<>();
        params.put("order_by", "");
        params.put("sort_direction", "ASC");
        params.put("first", 10);
        params.put("offset", 0);
        return params;
    }
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> filters(Map<String, Object> query) {
        Map<String, Object> outer = (Map<String, Object>) query.get("query");
        Map<String, Object> bool = (Map<String, Object>) outer.get("bool");
        return (List<Map<String, Object>>) bool.get("filter");
    }
    private boolean hasTermsFilter(Map<String, Object> query, String field, List<String> values) {
        return filters(query).stream().anyMatch(filter -> {
            Object terms = filter.get("terms");
            if (!(terms instanceof Map<?, ?> termsMap)) {
                return false;
            }
            return values.equals(termsMap.get(field));
        });
    }
}