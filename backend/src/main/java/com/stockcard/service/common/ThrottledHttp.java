package com.stockcard.service.common;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * GET helper shared by every macro data client (C1): spaces out requests per host, retries 429 / 5xx / I/O failures with an
 * exponential back-off, fails fast on other 4xx, and never leaks an API key into messages.
 */
public class ThrottledHttp {

    private static final Logger log = LoggerFactory.getLogger(ThrottledHttp.class);
    private static final Pattern API_KEY = Pattern.compile("(?i)api_key=[^&\\s\"']*");
    /** A server asking for more than this in Retry-After is not worth blocking the sync for; the normal back-off applies. */
    private static final long MAX_RETRY_AFTER_MS = 30_000;

    private static final int MAX_EXCERPT = 200;
    /** What RestTemplate sent for a {@code byte[]} response; RestClient sends no Accept of its own. */
    private static final MediaType[] ACCEPT = {
        MediaType.APPLICATION_OCTET_STREAM,
        MediaType.APPLICATION_JSON,
        new MediaType("application", "*+json"),
        MediaType.ALL
    };

    /**
     * {@code retries} extra attempts; the n-th retry waits {@code retryDelayMs × 2^(n-1)}. {@code defaultIntervalMs} is the minimum
     * gap between two requests to the same host, overridden per host by {@code hostIntervalsMs}.
     */
    public record Settings(int retries, long retryDelayMs, long defaultIntervalMs, Map<String, Long> hostIntervalsMs) {

        public Settings {
            hostIntervalsMs = Map.copyOf(hostIntervalsMs);
        }

        public static Settings of(int retries, long retryDelayMs) {
            return new Settings(retries, retryDelayMs, 0, Map.of());
        }
    }

    private final RestClient restClient;
    private final ObjectMapper mapper;
    private final Settings settings;
    private final Map<String, Long> lastRequestAt = new HashMap<>();

    public ThrottledHttp(RestClient restClient, ObjectMapper mapper, Settings settings) {
        this.restClient = restClient;
        this.mapper = mapper;
        this.settings = settings;
    }

    /** Replaces the value of any {@code api_key=...} parameter with {@code ***}. */
    public static String redact(String text) {
        return text == null ? null : API_KEY.matcher(text).replaceAll("api_key=***");
    }

    /** Host + path only; the query string may carry an API key. */
    public static String describe(URI uri) {
        return uri.getHost() + uri.getPath();
    }

    /** The URI is passed as-is (not a template), so already-encoded characters such as %5B are not encoded twice. */
    public JsonNode getJson(URI uri) {
        try {
            return mapper.readTree(getText(uri));
        } catch (JacksonException e) {
            throw new IllegalStateException("Invalid JSON from " + describe(uri));
        }
    }

    /** Decodes the body as UTF-8 (servers may omit the charset), dropping a leading BOM. */
    public String getText(URI uri) {
        String body = new String(getBytes(uri), StandardCharsets.UTF_8);
        if (body.isBlank()) throw new IllegalStateException("Empty response from " + describe(uri));
        return body.startsWith("\uFEFF") ? body.substring(1) : body;
    }

    public byte[] getBytes(URI uri) {
        byte[] body = fetch(uri, false);
        if (body == null) throw new IllegalStateException("Empty response from " + describe(uri));
        return body;
    }

    /** Like {@link #getBytes} but a 404 yields null (FactSet probes several candidate file names). */
    public byte[] getBytesOrNull(URI uri) {
        return fetch(uri, true);
    }

    private byte[] fetch(URI uri, boolean nullOn404) {
        RuntimeException last = null;
        for (int attempt = 0; attempt <= settings.retries(); attempt++) {
            throttle(uri.getHost());
            long retryAfterMs = -1;
            try {
                byte[] body =
                        restClient.get().uri(uri).accept(ACCEPT).retrieve().body(byte[].class);
                if (body == null || body.length == 0)
                    throw new IllegalStateException("Empty response from " + describe(uri));
                return body;
            } catch (HttpClientErrorException e) {
                if (nullOn404 && e.getStatusCode() == HttpStatus.NOT_FOUND) return null;
                if (e.getStatusCode() != HttpStatus.TOO_MANY_REQUESTS) throw new IllegalStateException(failure(uri, e));
                last = new IllegalStateException(failure(uri, e));
                retryAfterMs = retryAfterMs(e);
            } catch (HttpStatusCodeException e) {
                last = new IllegalStateException(failure(uri, e));
            } catch (RestClientException e) {
                last = new IllegalStateException("Request to " + describe(uri) + " failed: " + redact(e.getMessage()));
            }
            if (attempt < settings.retries()) {
                long delay = retryAfterMs >= 0 ? retryAfterMs : backoffMs(settings.retryDelayMs(), attempt);
                log.warn(
                        "{} (attempt {}/{}), retrying in {} ms",
                        last.getMessage(),
                        attempt + 1,
                        settings.retries() + 1,
                        delay);
                sleep(delay);
            }
        }
        throw last;
    }

    /** {@code base × 2^attempt}: the first retry waits {@code base}, the second twice that, and so on. */
    static long backoffMs(long base, int attempt) {
        return base * (1L << Math.min(attempt, 20));
    }

    /** Seconds from a numeric Retry-After header, capped; -1 when absent or unusable (HTTP-date form is ignored). */
    static long retryAfterMs(HttpStatusCodeException e) {
        String value =
                e.getResponseHeaders() == null ? null : e.getResponseHeaders().getFirst("Retry-After");
        if (value == null) return -1;
        try {
            long ms = Long.parseLong(value.trim()) * 1000;
            return ms >= 0 && ms <= MAX_RETRY_AFTER_MS ? ms : -1;
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    /** Waits until the host's minimum request interval has passed. */
    private void throttle(String host) {
        long interval = settings.hostIntervalsMs().getOrDefault(host, settings.defaultIntervalMs());
        if (interval <= 0) return;
        synchronized (lastRequestAt) {
            long wait = lastRequestAt.getOrDefault(host, 0L) + interval - System.currentTimeMillis();
            if (wait > 0) sleep(wait);
            lastRequestAt.put(host, System.currentTimeMillis());
        }
    }

    private static String failure(URI uri, HttpStatusCodeException e) {
        String body = e.getResponseBodyAsString();
        String excerpt = body.length() > MAX_EXCERPT ? body.substring(0, MAX_EXCERPT) : body;
        return "HTTP " + e.getStatusCode().value() + " from " + describe(uri)
                + (excerpt.isBlank() ? "" : ": " + redact(excerpt));
    }

    private static void sleep(long ms) {
        if (ms <= 0) return;
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting");
        }
    }
}
