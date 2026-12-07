package uk.gov.companieshouse.search.api.service.search.impl.advanced;

import static uk.gov.companieshouse.search.api.logging.LoggingUtils.getLogger;
import static uk.gov.companieshouse.search.api.util.CsvUtils.escapeReservedCsvCharacters;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.elasticsearch.action.search.SearchResponse;
import org.elasticsearch.common.unit.TimeValue;
import org.elasticsearch.search.SearchHit;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import uk.gov.companieshouse.search.api.elasticsearch.AdvancedSearchRequests;
import uk.gov.companieshouse.search.api.exception.SearchException;
import uk.gov.companieshouse.search.api.mapper.ElasticSearchResponseMapper;
import uk.gov.companieshouse.search.api.model.AdvancedSearchQueryParams;
import uk.gov.companieshouse.search.api.model.esdatamodel.Address;
import uk.gov.companieshouse.search.api.model.esdatamodel.Company;

/**
 * Exports every company matching an advanced search as CSV. Results are read from
 * Elasticsearch using a scroll and written straight to the response, so memory use
 * stays constant regardless of the number of results.
 */
@Service
public class AdvancedSearchCsvService {

    static final String CSV_HEADER = "company_name,company_number,company_status,company_type,company_subtype,"
            + "dissolution_date,incorporation_date,removed_date,registered_date,nature_of_business,"
            + "registered_office_address\n";

    private static final int BATCH_SIZE = 5000;
    private static final TimeValue SCROLL_KEEP_ALIVE = TimeValue.timeValueMinutes(2);

    private final AdvancedSearchRequests advancedSearchRequests;
    private final ElasticSearchResponseMapper elasticSearchResponseMapper;

    public AdvancedSearchCsvService(AdvancedSearchRequests advancedSearchRequests,
                                    ElasticSearchResponseMapper elasticSearchResponseMapper) {
        this.advancedSearchRequests = advancedSearchRequests;
        this.elasticSearchResponseMapper = elasticSearchResponseMapper;
    }

    /**
     * Runs the initial query so that "no results" and search errors can be reported before the
     * response is committed.
     *
     * @return the streaming body, or empty if there are no matching companies
     */
    public Optional<StreamingResponseBody> prepareCsv(AdvancedSearchQueryParams queryParams, String requestId)
            throws SearchException {
        SearchResponse firstPage;
        try {
            firstPage = advancedSearchRequests.startScroll(queryParams, BATCH_SIZE, SCROLL_KEEP_ALIVE);
        } catch (IOException e) {
            getLogger().error("Failed to start advanced search CSV export, request id: " + requestId, e);
            throw new SearchException("error occurred starting advanced search CSV export", e);
        }

        if (firstPage.getHits().getHits().length == 0) {
            clearScrollQuietly(firstPage.getScrollId());
            return Optional.empty();
        }

        return Optional.of(out -> writeCsv(firstPage, out, requestId));
    }

    private void writeCsv(SearchResponse firstPage, OutputStream out, String requestId) throws IOException {
        Writer writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
        String scrollId = firstPage.getScrollId();
        long written = 0;

        try {
            writer.write(CSV_HEADER);
            SearchResponse page = firstPage;
            while (page.getHits().getHits().length > 0) {
                for (SearchHit hit : page.getHits().getHits()) {
                    writer.write(toCsvRow(elasticSearchResponseMapper.mapAdvancedSearchResponse(hit)));
                    written++;
                }
                writer.flush();
                page = advancedSearchRequests.continueScroll(scrollId, SCROLL_KEEP_ALIVE);
                // the scroll id can change between responses; always clear the latest one
                scrollId = page.getScrollId() != null ? page.getScrollId() : scrollId;
            }
            getLogger().info("Advanced search CSV export complete, request id: " + requestId
                    + ", rows: " + written);
        } finally {
            clearScrollQuietly(scrollId);
        }
    }

    private void clearScrollQuietly(String scrollId) {
        if (scrollId == null) {
            return;
        }
        try {
            advancedSearchRequests.clearScroll(scrollId);
        } catch (IOException | RuntimeException e) {
            getLogger().error("Failed to clear scroll for advanced search CSV export", e);
        }
    }

    String toCsvRow(Company company) {
        return escapeReservedCsvCharacters(checkNull(company.getCompanyName())) + ","
                + checkNull(company.getCompanyNumber()) + ","
                + checkNull(company.getCompanyStatus()) + ","
                + checkNull(company.getCompanyType()) + ","
                + checkNull(company.getCompanySubtype()) + ","
                + checkNull(company.getDateOfCessation()) + ","
                + checkNull(company.getDateOfCreation()) + ","
                + checkNull(company.getDateOfCessation()) + ","
                + checkNull(company.getDateOfCreation()) + ","
                + escapeReservedCsvCharacters(checkNull(company.getSicCodes())) + ","
                + escapeReservedCsvCharacters(getAddressAsString(company.getRegisteredOfficeAddress())) + "\n";
    }

    private String checkNull(Object obj) {
        return obj == null ? "" : obj.toString();
    }

    private String getAddressAsString(Address address) {
        if (address == null) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        builder.append(address.getAddressLine1()).append(' ');
        builder.append(address.getLocality()).append(' ');
        if (address.getCountry() != null) {
            builder.append(address.getCountry()).append(' ');
        }
        builder.append(address.getPostalCode());
        return builder.toString();
    }
}
