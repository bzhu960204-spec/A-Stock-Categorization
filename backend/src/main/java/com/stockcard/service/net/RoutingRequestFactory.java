package com.stockcard.service.net;

import org.springframework.http.client.SimpleClientHttpRequestFactory;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.time.Duration;

/** Picks direct or proxied per request, from the request's host and the current {@link ProxySettingsService} settings. */
public class RoutingRequestFactory extends SimpleClientHttpRequestFactory {

    private final ProxySettingsService proxies;

    public RoutingRequestFactory(ProxySettingsService proxies, Duration connectTimeout, Duration readTimeout) {
        this.proxies = proxies;
        setConnectTimeout((int) connectTimeout.toMillis());
        setReadTimeout((int) readTimeout.toMillis());
    }

    @Override
    protected HttpURLConnection openConnection(URL url, Proxy ignored) throws IOException {
        return super.openConnection(url, proxies.proxyFor(url.getHost()));
    }
}
