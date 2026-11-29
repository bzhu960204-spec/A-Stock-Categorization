package com.stockcard.service.marketvaluation;

import com.stockcard.service.common.ThrottledHttp;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

/** The market valuation clients' {@link ThrottledHttp}: scraped sites get one request per second, FactSet one per 1.5 s. */
@Component
public class MvHttp extends ThrottledHttp {

    static final String FACTSET_HOST = "advantage.factset.com";

    @Autowired
    public MvHttp(@Qualifier("marketValuationRestClient") RestClient restClient, ObjectMapper mapper) {
        this(restClient, mapper, 2, 2000, 1000, 1500);
    }

    MvHttp(
            RestClient restClient,
            ObjectMapper mapper,
            int retries,
            long retryDelayMs,
            long defaultIntervalMs,
            long factsetIntervalMs) {
        super(
                restClient,
                mapper,
                new Settings(retries, retryDelayMs, defaultIntervalMs, Map.of(FACTSET_HOST, factsetIntervalMs)));
    }
}
