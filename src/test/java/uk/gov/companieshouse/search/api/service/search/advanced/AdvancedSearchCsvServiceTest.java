package uk.gov.companieshouse.search.api.service.search.advanced;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.apache.lucene.search.TotalHits;
import org.elasticsearch.action.search.SearchResponse;
import org.elasticsearch.common.unit.TimeValue;
import org.elasticsearch.search.SearchHit;
import org.elasticsearch.search.SearchHits;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import uk.gov.companieshouse.search.api.elasticsearch.AdvancedSearchRequests;
import uk.gov.companieshouse.search.api.exception.SearchException;
import uk.gov.companieshouse.search.api.mapper.ElasticSearchResponseMapper;
import uk.gov.companieshouse.search.api.model.AdvancedSearchQueryParams;
import uk.gov.companieshouse.search.api.model.esdatamodel.Company;
import uk.gov.companieshouse.search.api.service.search.impl.advanced.AdvancedSearchCsvService;

@ExtendWith(MockitoExtension.class)
class AdvancedSearchCsvServiceTest {

    private static final String REQUEST_ID = "123";

    @Mock
    private AdvancedSearchRequests requests;

    @Mock
    private ElasticSearchResponseMapper mapper;

    @InjectMocks
    private AdvancedSearchCsvService service;

    private final AdvancedSearchQueryParams params = new AdvancedSearchQueryParams();

    @Test
    void streamsEveryScrollPageAndClearsScroll() throws Exception {
        SearchHit hit1 = org.mockito.Mockito.mock(SearchHit.class);
        SearchHit hit2 = org.mockito.Mockito.mock(SearchHit.class);
        SearchHit hit3 = org.mockito.Mockito.mock(SearchHit.class);
        SearchResponse first = page("s1", hit1, hit2);
        SearchResponse second = page("s2", hit3);
        SearchResponse last = page("s3");
        when(requests.startScroll(eq(params), any(Integer.class), any(TimeValue.class))).thenReturn(first);
        when(requests.continueScroll(eq("s1"), any(TimeValue.class))).thenReturn(second);
        when(requests.continueScroll(eq("s2"), any(TimeValue.class))).thenReturn(last);
        when(mapper.mapAdvancedSearchResponse(hit1)).thenReturn(company("00000001", "One, Ltd"));
        when(mapper.mapAdvancedSearchResponse(hit2)).thenReturn(company("00000002", "Two"));
        when(mapper.mapAdvancedSearchResponse(hit3)).thenReturn(company("00000003", "Three"));

        Optional<StreamingResponseBody> body = service.prepareCsv(params, REQUEST_ID);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        body.orElseThrow().writeTo(out);

        String[] lines = out.toString(StandardCharsets.UTF_8).split("\n");
        assertEquals(4, lines.length);
        assertTrue(lines[0].startsWith("company_name,company_number"));
        assertTrue(lines[1].startsWith("\"One, Ltd\",00000001,"));
        assertTrue(lines[3].startsWith("Three,00000003,"));
        verify(requests).clearScroll("s3");
    }

    @Test
    void returnsEmptyAndClearsScrollWhenNoResults() throws Exception {
        SearchResponse empty = page("s1");
        when(requests.startScroll(eq(params), any(Integer.class), any(TimeValue.class))).thenReturn(empty);

        assertTrue(service.prepareCsv(params, REQUEST_ID).isEmpty());
        verify(requests).clearScroll("s1");
        verify(requests, never()).continueScroll(any(), any());
    }

    @Test
    void wrapsStartFailureInSearchException() throws Exception {
        when(requests.startScroll(eq(params), any(Integer.class), any(TimeValue.class)))
                .thenThrow(new IOException("boom"));

        assertThrows(SearchException.class, () -> service.prepareCsv(params, REQUEST_ID));
    }

    private SearchResponse page(String scrollId, SearchHit... hits) {
        SearchResponse response = org.mockito.Mockito.mock(SearchResponse.class);
        when(response.getHits()).thenReturn(
                new SearchHits(hits, new TotalHits(hits.length, TotalHits.Relation.EQUAL_TO), 1f));
        org.mockito.Mockito.lenient().when(response.getScrollId()).thenReturn(scrollId);
        return response;
    }

    private Company company(String number, String name) {
        Company company = new Company();
        company.setCompanyNumber(number);
        company.setCompanyName(name);
        return company;
    }
}
