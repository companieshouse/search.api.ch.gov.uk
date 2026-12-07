package uk.gov.companieshouse.search.api.elasticsearch;

import org.elasticsearch.action.search.SearchRequest;
import org.elasticsearch.action.search.SearchResponse;
import org.elasticsearch.action.search.SearchScrollRequest;
import org.elasticsearch.common.unit.TimeValue;
import org.elasticsearch.search.SearchHits;
import org.elasticsearch.search.builder.SearchSourceBuilder;
import org.springframework.stereotype.Component;
import uk.gov.companieshouse.logging.util.DataMap;
import uk.gov.companieshouse.search.api.logging.LoggingUtils;
import uk.gov.companieshouse.search.api.model.AdvancedSearchQueryParams;
import uk.gov.companieshouse.search.api.service.rest.impl.AdvancedSearchRestClientService;

import java.io.IOException;
import java.util.Map;
import uk.gov.companieshouse.search.api.util.ConfiguredIndexNamesProvider;

@Component
public class AdvancedSearchRequests {

    private final AdvancedSearchRestClientService restClientService;
    private final AdvancedSearchQueries advancedSearchQueries;
    private final ConfiguredIndexNamesProvider indices;

    public AdvancedSearchRequests(AdvancedSearchRestClientService restClientService,
        AdvancedSearchQueries advancedSearchQueries, ConfiguredIndexNamesProvider indices) {
        this.restClientService = restClientService;
        this.advancedSearchQueries = advancedSearchQueries;
        this.indices = indices;
    }

    public SearchHits getCompanies(AdvancedSearchQueryParams queryParams, String requestId) throws IOException {
        Map<String, Object> logMap = new DataMap.Builder()
                .requestId(requestId)
                .build().getLogMap();
        LoggingUtils.getLogger().info("Building advanced search request", logMap);

        SearchRequest searchRequest = new SearchRequest();
        searchRequest.indices(indices.advanced());

        SearchSourceBuilder sourceBuilder = new SearchSourceBuilder();

        sourceBuilder.size(queryParams.getSize());
        sourceBuilder.from(queryParams.getStartIndex());
        sourceBuilder.trackTotalHits(true);

        searchRequest.source(sourceBuilder.query(advancedSearchQueries.buildAdvancedSearchQuery(queryParams)));

        SearchResponse searchResponse = restClientService.search(searchRequest);

        return searchResponse.getHits();
    }

    /**
     * Opens a scroll over every company matching the query, bypassing the max result window
     * so that exports are not limited to 10,000 results.
     */
    public SearchResponse startScroll(AdvancedSearchQueryParams queryParams, int batchSize,
                                      TimeValue keepAlive) throws IOException {
        SearchRequest searchRequest = new SearchRequest();
        searchRequest.indices(indices.advanced());
        searchRequest.scroll(keepAlive);

        SearchSourceBuilder sourceBuilder = new SearchSourceBuilder();
        sourceBuilder.size(batchSize);
        sourceBuilder.trackTotalHits(true);
        sourceBuilder.sort("_doc");

        searchRequest.source(sourceBuilder.query(advancedSearchQueries.buildAdvancedSearchQuery(queryParams)));
        return restClientService.search(searchRequest);
    }

    public SearchResponse continueScroll(String scrollId, TimeValue keepAlive) throws IOException {
        return restClientService.scroll(new SearchScrollRequest(scrollId).scroll(keepAlive));
    }

    public void clearScroll(String scrollId) throws IOException {
        restClientService.clearScroll(scrollId);
    }
}
