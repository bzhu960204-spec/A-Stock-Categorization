package com.stockcard.config;

import com.stockcard.service.net.ProxySettingsService;
import com.stockcard.service.net.RoutingRequestFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * Shared HTTP clients for external data sources; timeouts keep a slow upstream from tying up request threads. All of them route
 * each request direct or through the proxy according to the per-source proxy settings (首页 ⚙ → 网络代理).
 * <p>
 * The explicit request factory keeps Boot's {@code spring.http.client.*} defaults (a different HTTP client, no read timeout) out.
 * Unlike {@code RestTemplate}, {@code RestClient} sends no Accept header derived from the response type, so callers set it.
 */
@Configuration
public class HttpClientConfig {

    @Bean
    public RestClient externalRestClient(RestClient.Builder builder, ProxySettingsService proxies,
                                         @Value("${app.http.connect-timeout:5s}") Duration connectTimeout,
                                         @Value("${app.http.read-timeout:15s}") Duration readTimeout) {
        return builder
                .requestFactory(new RoutingRequestFactory(proxies, connectTimeout, readTimeout))
                .build();
    }

    /** Longer read timeout for the liquidity monitor: historical back-fills return a few hundred KB per request. */
    @Bean
    public RestClient liquidityRestClient(RestClient.Builder builder, ProxySettingsService proxies,
                                          @Value("${app.http.connect-timeout:5s}") Duration connectTimeout,
                                          @Value("${app.liquidity.read-timeout:60s}") Duration readTimeout) {
        return builder
                .requestFactory(new RoutingRequestFactory(proxies, connectTimeout, readTimeout))
                .defaultHeader("User-Agent", "stock-card/1.0")
                .build();
    }

    /** Market valuation monitor: multpl / worldperatio / Yahoo reject non-browser agents, FactSet PDFs are ~1 MB each. */
    @Bean
    public RestClient marketValuationRestClient(RestClient.Builder builder, ProxySettingsService proxies,
                                                @Value("${app.http.connect-timeout:5s}") Duration connectTimeout,
                                                @Value("${app.market-valuation.read-timeout:60s}") Duration readTimeout) {
        return builder
                .requestFactory(new RoutingRequestFactory(proxies, connectTimeout, readTimeout))
                .defaultHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0 Safari/537.36 stock-card/1.0")
                .build();
    }
}
