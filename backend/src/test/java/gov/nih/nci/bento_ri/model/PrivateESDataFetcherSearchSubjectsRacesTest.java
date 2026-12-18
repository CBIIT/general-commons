package gov.nih.nci.bento_ri.model;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import gov.nih.nci.bento.model.ConfigurationDAO;
import gov.nih.nci.bento.service.ESService;
import org.apache.http.util.EntityUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.opensearch.client.Request;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

/**
 * Unit tests for the races facet added to searchSubjects.
 * Each race value is a string. OpenSearch queries are built for real;
 * ESService.send responses are stubbed.
 */
class PrivateESDataFetcherSearchSubjectsRacesTest {

    private static final String WHITE = "White";
    private static final String ASIAN = "Asian";
    private static final String BLACK = "Black or African American";

    private static final List<String> COUNT_ENDPOINTS = List.of(
            "/dashboard_participant/_count",
            "/dashboard_sample/_count",
            "/dashboard_file/_count",
            "/dashboard_protocol/_count"
    );

    private final Gson gson = new Gson();
    private PrivateESDataFetcher fetcher;
    private List<CapturedRequest> capturedRequests;
    private JsonArray mainRaceBuckets;
    private JsonArray filterRaceBuckets;

    // Spy ESService so the query is built for real, and stub send so no search is sent.
    // Race buckets are string keys such as "White", matching the indexed races value.
    @BeforeEach
    void setUp() throws Exception {
        ConfigurationDAO config = mock(ConfigurationDAO.class);
        ESService esService = spy(new ESService(config));
        fetcher = new PrivateESDataFetcher(esService, mock(MemgraphDataFetcher.class));
        capturedRequests = new ArrayList<>();

        mainRaceBuckets = buckets(
                bucket(WHITE, 42),
                bucket(ASIAN, 18)
        );
        filterRaceBuckets = buckets(
                bucket(WHITE, 42),
                bucket(ASIAN, 18),
                bucket(BLACK, 12)
        );

        doAnswer(invocation -> {
            Request request = invocation.getArgument(0);
            String endpoint = request.getEndpoint();
            String json = request.getEntity() == null ? "{}" : EntityUtils.toString(request.getEntity());
            JsonObject body = gson.fromJson(json, JsonObject.class);
            capturedRequests.add(new CapturedRequest(endpoint, body));
            return stubResponse(endpoint, body);
        }).when(esService).send(any(Request.class));
    }

    // An unfiltered search requests a races terms aggregation and returns string group keys.
    @Test
    @SuppressWarnings("unchecked")
    void shouldAggregateRacesWithoutFilterWhenUnfiltered() throws Exception {
        Map<String, Object> result = fetcher.searchSubjects(new HashMap<>());

        CapturedRequest mainFileSearch = findMainFileSearch();
        JsonObject racesAgg = mainFileSearch.body().getAsJsonObject("aggregations").getAsJsonObject("races");
        assertEquals("races", racesAgg.getAsJsonObject("terms").get("field").getAsString());
        assertFalse(hasTermsField(mainFileSearch.body(), "races"));
        assertTrue(findSingleAggRequests("/dashboard_file/_search", "races").isEmpty());

        List<Map<String, Object>> expected = List.of(
                Map.of("group", WHITE, "subjects", 42),
                Map.of("group", ASIAN, "subjects", 18)
        );
        assertEquals(expected, result.get("subjectCountByRace"));
        assertEquals(expected, result.get("filterSubjectCountByRace"));
        assertInstanceOf(String.class, ((List<Map<String, Object>>) result.get("subjectCountByRace")).get(0).get("group"));
    }

    // An empty races list is ignored and does not trigger a second filter aggregation.
    @Test
    void shouldIgnoreEmptyRacesFilter() throws Exception {
        Map<String, Object> params = new HashMap<>();
        params.put("races", List.of());

        Map<String, Object> result = fetcher.searchSubjects(params);

        for (String endpoint : COUNT_ENDPOINTS) {
            assertFalse(hasTermsField(findRequest(endpoint).body(), "races"),
                    () -> "Expected no races terms filter on " + endpoint);
        }
        assertFalse(hasTermsField(findMainFileSearch().body(), "races"));
        assertTrue(findSingleAggRequests("/dashboard_file/_search", "races").isEmpty());
        assertEquals(result.get("subjectCountByRace"), result.get("filterSubjectCountByRace"));
    }

    // Each selected race is a string in the terms filter on the count queries and the main aggregation.
    @Test
    void shouldApplyStringRacesTermsFilterToCountsAndMainAggregations() throws Exception {
        Map<String, Object> params = new HashMap<>();
        params.put("races", List.of(WHITE, ASIAN));

        fetcher.searchSubjects(params);

        for (String endpoint : COUNT_ENDPOINTS) {
            JsonObject body = findRequest(endpoint).body();
            assertTrue(hasStringTermsFilter(body, "races", List.of(WHITE, ASIAN)),
                    () -> "Expected string races terms filter on " + endpoint);
        }
        assertTrue(hasStringTermsFilter(findMainFileSearch().body(), "races", List.of(WHITE, ASIAN)));
    }

    // filterSubjectCountByRace excludes the selected string so the other race strings keep their counts.
    @Test
    void shouldExcludeRacesFromDisjunctiveFilterSubjectCountByRace() throws Exception {
        mainRaceBuckets = buckets(bucket(WHITE, 42));
        Map<String, Object> params = new HashMap<>();
        params.put("races", List.of(WHITE));

        Map<String, Object> result = fetcher.searchSubjects(params);

        List<CapturedRequest> raceFilterRequests = disjunctiveRaceRequests();
        assertEquals(1, raceFilterRequests.size());
        assertFalse(hasTermsField(raceFilterRequests.get(0).body(), "races"));

        assertEquals(List.of(Map.of("group", WHITE, "subjects", 42)), result.get("subjectCountByRace"));
        assertEquals(List.of(
                Map.of("group", WHITE, "subjects", 42),
                Map.of("group", ASIAN, "subjects", 18),
                Map.of("group", BLACK, "subjects", 12)
        ), result.get("filterSubjectCountByRace"));
    }

    // A string race value stays a string when combined with another string facet.
    @Test
    void shouldCombineStringRaceWithSex() throws Exception {
        Map<String, Object> params = new HashMap<>();
        params.put("races", List.of(WHITE));
        params.put("sex", List.of("Female"));

        fetcher.searchSubjects(params);

        for (String endpoint : COUNT_ENDPOINTS) {
            JsonObject countBody = findRequest(endpoint).body();
            assertTrue(hasStringTermsFilter(countBody, "races", List.of(WHITE)));
            assertTrue(hasStringTermsFilter(countBody, "sex", List.of("Female")));
        }

        List<CapturedRequest> raceFilterReqs = disjunctiveRaceRequests();
        assertEquals(1, raceFilterReqs.size());
        assertFalse(hasTermsField(raceFilterReqs.get(0).body(), "races"));
        assertTrue(hasStringTermsFilter(raceFilterReqs.get(0).body(), "sex", List.of("Female")));

        List<CapturedRequest> sexFilterReqs = findSingleAggRequests("/dashboard_file/_search", "sex");
        assertEquals(1, sexFilterReqs.size());
        assertFalse(hasTermsField(sexFilterReqs.get(0).body(), "sex"));
        assertTrue(hasStringTermsFilter(sexFilterReqs.get(0).body(), "races", List.of(WHITE)));
    }

    // Empty races buckets come back as an empty list, not null.
    @Test
    void shouldReturnEmptyListWhenRaceBucketsAreEmpty() throws Exception {
        mainRaceBuckets = new JsonArray();

        Map<String, Object> result = fetcher.searchSubjects(new HashMap<>());

        assertNotNull(result.get("subjectCountByRace"));
        assertNotNull(result.get("filterSubjectCountByRace"));
        assertEquals(List.of(), result.get("subjectCountByRace"));
        assertEquals(List.of(), result.get("filterSubjectCountByRace"));
    }

    // Returns a count, a range maximum, or term buckets for whatever aggregations the request asked for.
    // The disjunctive filterSubjectCountByRace call is the dashboard_race search that drops the races filter
    // after an earlier dashboard_race search kept it. That call gets the unfiltered buckets.
    private JsonObject stubResponse(String endpoint, JsonObject body) {
        if (endpoint.endsWith("/_count")) {
            JsonObject count = new JsonObject();
            count.addProperty("count", 5);
            return count;
        }
        if ("/study/_search".equals(endpoint)) {
            JsonObject aggs = new JsonObject();
            JsonObject participants = new JsonObject();
            participants.addProperty("value", 500);
            JsonObject samples = new JsonObject();
            samples.addProperty("value", 1000);
            aggs.add("number_of_participants", participants);
            aggs.add("number_of_samples", samples);
            JsonObject root = new JsonObject();
            root.add("aggregations", aggs);
            return root;
        }
        JsonObject requestedAggs = body.getAsJsonObject("aggregations");
        JsonObject responseAggs = new JsonObject();
        boolean isSingleRaceFilterRequest = "/dashboard_race/_search".equals(endpoint)
                && requestedAggs.size() == 1
                && requestedAggs.has("races")
                && !hasTermsField(body, "races")
                && earlierFilteredRaceRequest();
        for (String key : requestedAggs.keySet()) {
            JsonObject aggObj = new JsonObject();
            if ("races".equals(key)) {
                aggObj.add("buckets", isSingleRaceFilterRequest ? filterRaceBuckets : mainRaceBuckets);
            } else {
                aggObj.add("buckets", new JsonArray());
            }
            responseAggs.add(key, aggObj);
        }
        JsonObject root = new JsonObject();
        root.add("aggregations", responseAggs);
        return root;
    }

    // First captured request for an endpoint, used for the four _count calls.
    private CapturedRequest findRequest(String endpoint) {
        return capturedRequests.stream()
                .filter(req -> endpoint.equals(req.endpoint()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No request captured for " + endpoint));
    }

    // The dashboard file search that aggregates every facet at once, including races.
    private CapturedRequest findMainFileSearch() {
        return capturedRequests.stream()
                .filter(req -> "/dashboard_file/_search".equals(req.endpoint()))
                .filter(req -> req.body().has("aggregations")
                        && req.body().getAsJsonObject("aggregations").size() > 1)
                .findFirst()
                .orElseThrow(() -> new AssertionError("No main /dashboard_file/_search request captured"));
    }

    // The dashboard_race search that aggregates races after dropping the selected races filter.
    private List<CapturedRequest> disjunctiveRaceRequests() {
        return findSingleAggRequests("/dashboard_race/_search", "races").stream()
                .filter(req -> !hasTermsField(req.body(), "races"))
                .toList();
    }

    // True when an earlier dashboard_race search in this call still applied a races terms filter.
    private boolean earlierFilteredRaceRequest() {
        int last = capturedRequests.size() - 1;
        for (int i = 0; i < last; i++) {
            CapturedRequest req = capturedRequests.get(i);
            if ("/dashboard_race/_search".equals(req.endpoint()) && hasTermsField(req.body(), "races")) {
                return true;
            }
        }
        return false;
    }

    // Requests that aggregate only one field. filterSubjectCountByRace and filterSubjectCountBySex look like this.
    private List<CapturedRequest> findSingleAggRequests(String endpoint, String aggName) {
        return capturedRequests.stream()
                .filter(req -> endpoint.equals(req.endpoint()))
                .filter(req -> req.body().has("aggregations")
                        && req.body().getAsJsonObject("aggregations").size() == 1
                        && req.body().getAsJsonObject("aggregations").has(aggName))
                .toList();
    }

    // The bool.filter list from a built OpenSearch query.
    private JsonArray filters(JsonObject body) {
        return body.getAsJsonObject("query")
                .getAsJsonObject("bool")
                .getAsJsonArray("filter");
    }

    // True when bool.filter contains a terms clause for the field, regardless of its values.
    private boolean hasTermsField(JsonObject body, String field) {
        for (JsonElement element : filters(body)) {
            JsonObject filter = element.getAsJsonObject();
            if (filter.has("terms") && filter.getAsJsonObject("terms").has(field)) {
                return true;
            }
        }
        return false;
    }

    // True when bool.filter has a terms clause whose values are exactly these strings, in order.
    private boolean hasStringTermsFilter(JsonObject body, String field, List<String> expectedValues) {
        for (JsonElement element : filters(body)) {
            JsonObject filter = element.getAsJsonObject();
            if (!filter.has("terms") || !filter.getAsJsonObject("terms").has(field)) {
                continue;
            }
            JsonArray values = filter.getAsJsonObject("terms").getAsJsonArray(field);
            List<String> actual = new ArrayList<>();
            for (JsonElement value : values) {
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                    return false;
                }
                actual.add(value.getAsString());
            }
            if (expectedValues.equals(actual)) {
                return true;
            }
        }
        return false;
    }

    // Builds the buckets array OpenSearch would return for a terms aggregation.
    private static JsonArray buckets(JsonObject... items) {
        JsonArray arr = new JsonArray();
        for (JsonObject item : items) {
            arr.add(item);
        }
        return arr;
    }

    // One terms bucket. key is the race string; doc_count becomes the subjects count.
    private static JsonObject bucket(String key, int docCount) {
        JsonObject obj = new JsonObject();
        obj.addProperty("key", key);
        obj.addProperty("doc_count", docCount);
        return obj;
    }

    // One OpenSearch request captured from ESService.send: its endpoint and parsed JSON body.
    private record CapturedRequest(String endpoint, JsonObject body) {}
}
