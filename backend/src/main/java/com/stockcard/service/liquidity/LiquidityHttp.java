package com.stockcard.service.liquidity;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stockcard.service.common.ThrottledHttp;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.Map;

/** The liquidity clients' {@link ThrottledHttp}: NY Fed / Treasury / Fed press releases, two retries, no per-host spacing. */
@Component
public class LiquidityHttp extends ThrottledHttp {

    @Autowired
    public LiquidityHttp(@Qualifier("liquidityRestTemplate") RestTemplate restTemplate, ObjectMapper mapper) {
        this(restTemplate, mapper, 2, 2000);
    }

    LiquidityHttp(RestTemplate restTemplate, ObjectMapper mapper, int retries, long retryDelayMs) {
        super(restTemplate, mapper, new Settings(retries, retryDelayMs, 0, Map.of()));
    }
}
