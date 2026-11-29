package com.stockcard.service.liquidity;

import tools.jackson.databind.ObjectMapper;
import com.stockcard.service.common.ThrottledHttp;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

/** The liquidity clients' {@link ThrottledHttp}: NY Fed / Treasury / Fed press releases, two retries, no per-host spacing. */
@Component
public class LiquidityHttp extends ThrottledHttp {

    @Autowired
    public LiquidityHttp(@Qualifier("liquidityRestClient") RestClient restClient, ObjectMapper mapper) {
        this(restClient, mapper, 2, 2000);
    }

    LiquidityHttp(RestClient restClient, ObjectMapper mapper, int retries, long retryDelayMs) {
        super(restClient, mapper, new Settings(retries, retryDelayMs, 0, Map.of()));
    }
}
