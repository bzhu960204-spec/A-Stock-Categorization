package com.stockcard.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.stockcard.service.net.ProxySettingsService;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.http.client.autoconfigure.HttpClientAutoConfiguration;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * Guards the external HTTP clients against framework upgrades: Spring Boot may switch the default request factory or apply its own
 * timeout settings, so check against real sockets that our read timeouts and per-host proxy routing still take effect.
 */
class HttpClientConfigTest {

    private static final String[] BEANS = {"externalRestClient", "liquidityRestClient", "marketValuationRestClient"};

    private final ProxySettingsService proxies = mock(ProxySettingsService.class);
    private final List<ServerSocket> sockets = new ArrayList<>();

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            // SpringApplication registers this in the real app; needed to bind "300ms" to the Duration parameters.
            .withInitializer(
                    ctx -> ctx.getBeanFactory().setConversionService(ApplicationConversionService.getSharedInstance()))
            .withConfiguration(
                    AutoConfigurations.of(HttpClientAutoConfiguration.class, RestClientAutoConfiguration.class))
            .withUserConfiguration(HttpClientConfig.class)
            .withBean(ProxySettingsService.class, () -> proxies)
            .withPropertyValues(
                    "app.http.connect-timeout=2s",
                    "app.http.read-timeout=300ms",
                    "app.liquidity.read-timeout=300ms",
                    "app.market-valuation.read-timeout=300ms");

    @AfterEach
    void closeSockets() throws IOException {
        for (ServerSocket s : sockets) s.close();
    }

    @Test
    void readTimeoutIsAppliedToEveryClient() throws IOException {
        when(proxies.proxyFor(anyString())).thenReturn(Proxy.NO_PROXY);
        ServerSocket silent = listen();
        // Accepts connections but never answers, so only the read timeout can end the request.
        daemon(() -> {
            List<Socket> held = new ArrayList<>();
            while (!silent.isClosed()) held.add(silent.accept());
        });
        String url = "http://127.0.0.1:" + silent.getLocalPort() + "/slow";

        runner.run(ctx -> {
            for (String bean : BEANS) {
                RestClient rest = ctx.getBean(bean, RestClient.class);
                assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
                    long start = System.nanoTime();
                    assertThatThrownBy(() -> rest.get().uri(url).retrieve().body(String.class))
                            .as(bean)
                            .isInstanceOf(ResourceAccessException.class)
                            .hasRootCauseInstanceOf(SocketTimeoutException.class);
                    assertThat(Duration.ofNanos(System.nanoTime() - start))
                            .as(bean)
                            .isLessThan(Duration.ofSeconds(5));
                });
            }
        });
    }

    @Test
    void requestsAreRoutedThroughTheProxyChosenForTheirHost() throws IOException {
        ServerSocket proxyServer = listen();
        List<String> received = new CopyOnWriteArrayList<>();
        daemon(() -> {
            while (!proxyServer.isClosed()) {
                try (Socket s = proxyServer.accept()) {
                    BufferedReader in =
                            new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.ISO_8859_1));
                    StringBuilder head = new StringBuilder();
                    for (String line = in.readLine(); line != null && !line.isEmpty(); line = in.readLine())
                        head.append(line).append('\n');
                    received.add(head.toString());
                    OutputStream out = s.getOutputStream();
                    out.write(
                            "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok"
                                    .getBytes(StandardCharsets.ISO_8859_1));
                    out.flush();
                }
            }
        });
        Proxy proxy = new Proxy(
                Proxy.Type.HTTP, new InetSocketAddress(InetAddress.getLoopbackAddress(), proxyServer.getLocalPort()));
        when(proxies.proxyFor("upstream.invalid")).thenReturn(proxy);

        runner.run(ctx -> {
            for (String bean : BEANS) {
                assertThat(ctx.getBean(bean, RestClient.class)
                                .get()
                                .uri("http://upstream.invalid/data?x=1")
                                .retrieve()
                                .body(String.class))
                        .as(bean)
                        .isEqualTo("ok");
            }
        });

        assertThat(received)
                .hasSize(BEANS.length)
                .allSatisfy(head -> assertThat(head).startsWith("GET http://upstream.invalid/data?x=1 HTTP/1.1\n"));
        assertThat(received.get(1)).contains("User-Agent: stock-card/1.0\n");
        assertThat(received.get(2)).containsPattern("User-Agent: Mozilla/5\\.0 .* stock-card/1\\.0\n");
    }

    private ServerSocket listen() throws IOException {
        ServerSocket s = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        sockets.add(s);
        return s;
    }

    private interface IoTask {
        void run() throws IOException;
    }

    private static void daemon(IoTask task) {
        Thread t = new Thread(() -> {
            try {
                task.run();
            } catch (IOException ignored) {
                // socket closed by @AfterEach
            }
        });
        t.setDaemon(true);
        t.start();
    }
}
