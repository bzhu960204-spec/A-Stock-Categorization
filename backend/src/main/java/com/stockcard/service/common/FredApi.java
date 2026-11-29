package com.stockcard.service.common;

import com.stockcard.service.AppConfigService;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * The one FRED client (C1): both monitors share the API key, the unit cache and the request spacing (FRED allows 120 requests a
 * minute per key, and the two syncs may run at the same time).
 */
@Component
public class FredApi {

    static final String BASE = "https://api.stlouisfed.org/fred";
    static final String HOST = "api.stlouisfed.org";
    private static final long INTERVAL_MS = 500;

    private final ThrottledHttp http;
    private final AppConfigService config;
    /** A series' unit never changes, so the metadata request is made once per series, not on every sync. */
    private final Map<String, Double> divisors = new ConcurrentHashMap<>();

    @Autowired
    public FredApi(
            @Qualifier("liquidityRestClient") RestClient restClient, ObjectMapper mapper, AppConfigService config) {
        this(
                new ThrottledHttp(
                        restClient, mapper, new ThrottledHttp.Settings(2, 2000, 0, Map.of(HOST, INTERVAL_MS))),
                config);
    }

    public FredApi(ThrottledHttp http, AppConfigService config) {
        this.http = http;
        this.config = config;
    }

    /** The configured key; a {@link MissingApiKeyException} (=> the source is SKIPPED, not FAILED) when there is none. */
    public String requireKey() {
        String key = config.resolveFredApiKey();
        if (key == null || key.isBlank()) throw new MissingApiKeyException("未配置 FRED API Key");
        return key;
    }

    /** Observations of {@code fredId} in {@code [start, end]}, converted to billions where FRED reports millions. */
    public List<SeriesPoint> observations(String key, String fredId, LocalDate start, LocalDate end) {
        double divisor = divisors.computeIfAbsent(fredId, id -> unitDivisor(http.getJson(seriesUri(id, key))));
        List<SeriesPoint> out = new ArrayList<>();
        for (SeriesPoint p : parseObservations(http.getJson(observationsUri(fredId, key, start, end)), divisor)) {
            if (!p.date().isBefore(start) && !p.date().isAfter(end)) out.add(p);
        }
        return out;
    }

    /** Divisor that converts a series to billions: "Millions of ..." / 1000; Billions and Percent are kept as-is. */
    public static double unitDivisor(JsonNode seriesResponse) {
        String units = seriesResponse.path("seriess").path(0).path("units").asString("");
        return units.contains("Millions") ? 1000.0 : 1.0;
    }

    /** Parses {@code observations[]}; FRED's missing value "." is skipped. */
    public static List<SeriesPoint> parseObservations(JsonNode root, double divisor) {
        List<SeriesPoint> out = new ArrayList<>();
        for (JsonNode o : root.path("observations")) {
            LocalDate date = date(o.path("date").asString(""));
            Double value = number(o.path("value").asString(""));
            if (date != null && value != null) out.add(new SeriesPoint(date, value / divisor));
        }
        return out;
    }

    private static LocalDate date(String text) {
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static Double number(String text) {
        try {
            double v = Double.parseDouble(text.trim());
            return Double.isFinite(v) ? v : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static URI seriesUri(String fredId, String key) {
        return URI.create(BASE + "/series?series_id=" + fredId + "&api_key=" + encode(key) + "&file_type=json");
    }

    private static URI observationsUri(String fredId, String key, LocalDate start, LocalDate end) {
        return URI.create(BASE + "/series/observations?series_id=" + fredId + "&api_key=" + encode(key)
                + "&file_type=json&observation_start=" + start + "&observation_end=" + end);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
