package com.stockcard.service.marketvaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stockcard.service.common.ThrottledHttp;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.Map;

/** The market valuation clients' {@link ThrottledHttp}: scraped sites get one request per second, FactSet one per 1.5 s. */
@Component
public class MvHttp extends ThrottledHttp {

    static final String FACTSET_HOST = "advantage.factset.com";

    @Autowired
    public MvHttp(@Qualifier("marketValuationRestTemplate") RestTemplate restTemplate, ObjectMapper mapper) {
        this(restTemplate, mapper, 2, 2000, 1000, 1500);
    }

    MvHttp(RestTemplate restTemplate, ObjectMapper mapper, int retries, long retryDelayMs, long defaultIntervalMs, long factsetIntervalMs) {
        super(restTemplate, mapper, new Settings(retries, retryDelayMs, defaultIntervalMs, Map.of(FACTSET_HOST, factsetIntervalMs)));
    }
}
