package com.stockcard.service.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.URI;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

class ThrottledHttpTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String URL = "https://markets.newyorkfed.org/api/rp/results/search.json?startDate=2026-01-01";

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server =
            MockRestServiceServer.bindTo(builder).build();
    private final RestClient restClient = builder.build();

    private ThrottledHttp http(int retries) {
        return http(restClient, retries);
    }

    private static ThrottledHttp http(RestClient client, int retries) {
        return new ThrottledHttp(client, MAPPER, ThrottledHttp.Settings.of(retries, 0));
    }

    @Test
    void errorMessagesNeverContainTheApiKey() {
        String url = "https://api.stlouisfed.org/fred/series?series_id=NOPE&api_key=SECRET99&file_type=json";
        server.expect(requestTo(url))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error_message\":\"Bad Request. The series does not exist. api_key=SECRET99\"}"));

        assertThatThrownBy(() -> http(0).getJson(URI.create(url)))
                .hasMessageContaining("400")
                .hasMessageContaining("series does not exist")
                .hasMessageNotContaining("SECRET99");
    }

    @Test
    void retriesServerErrorsButNotClientErrors() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.BAD_GATEWAY));
        server.expect(requestTo(URL)).andRespond(withSuccess("{\"ok\":true}", MediaType.APPLICATION_JSON));
        ThrottledHttp http = http(2);

        assertThat(http.getJson(URI.create(URL)).path("ok").asBoolean()).isTrue();
        server.verify();

        RestClient.Builder strictBuilder = RestClient.builder();
        MockRestServiceServer strict =
                MockRestServiceServer.bindTo(strictBuilder).build();
        strict.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> http(strictBuilder.build(), 2).getJson(URI.create(URL)))
                .hasMessageContaining("400");
        strict.verify(); // exactly one request: a 400 is not retried
    }

    @Test
    void tooManyRequestsIsRetriedAndGivesUpAfterTheLastAttempt() {
        HttpHeaders headers = new HttpHeaders();
        headers.add("Retry-After", "0");
        server.expect(times(3), requestTo(URL))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).headers(headers));

        assertThatThrownBy(() -> http(2).getText(URI.create(URL))).hasMessageContaining("429");
        server.verify();
    }

    @Test
    void notFoundIsNullOnlyForTheProbingCall() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThat(http(2).getBytesOrNull(URI.create(URL))).isNull();

        RestClient.Builder againBuilder = RestClient.builder();
        MockRestServiceServer again = MockRestServiceServer.bindTo(againBuilder).build();
        again.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> http(againBuilder.build(), 2).getBytes(URI.create(URL)))
                .hasMessageContaining("404");
    }

    @Test
    void sendsTheAcceptHeaderRestTemplateUsedToDeriveForByteArrays() {
        server.expect(requestTo(URL))
                .andExpect(header("Accept", "application/octet-stream, application/json, application/*+json, */*"))
                .andRespond(withSuccess("x", MediaType.TEXT_PLAIN));
        http(0).getText(URI.create(URL));
        server.verify();
    }

    @Test
    void decodesUtf8AndDropsTheBom() {
        server.expect(requestTo(URL)).andRespond(withSuccess("\uFEFF名称", MediaType.TEXT_PLAIN));
        assertThat(http(0).getText(URI.create(URL))).isEqualTo("名称");
    }

    @Test
    void backoffDoublesWithEveryAttempt() {
        assertThat(ThrottledHttp.backoffMs(2000, 0)).isEqualTo(2000);
        assertThat(ThrottledHttp.backoffMs(2000, 1)).isEqualTo(4000);
        assertThat(ThrottledHttp.backoffMs(2000, 2)).isEqualTo(8000);
    }

    @Test
    void requestsToAThrottledHostAreSpacedOut() {
        server.expect(times(2), requestTo(URL)).andRespond(withSuccess("x", MediaType.TEXT_PLAIN));
        ThrottledHttp http = new ThrottledHttp(
                restClient, MAPPER, new ThrottledHttp.Settings(0, 0, 0, Map.of("markets.newyorkfed.org", 150L)));

        long start = System.nanoTime();
        http.getText(URI.create(URL));
        http.getText(URI.create(URL));

        assertThat((System.nanoTime() - start) / 1_000_000).isGreaterThanOrEqualTo(140);
    }

    @Test
    void redactReplacesTheKeyValue() {
        assertThat(ThrottledHttp.redact("GET https://x/y?series_id=A&api_key=abc123&file_type=json"))
                .isEqualTo("GET https://x/y?series_id=A&api_key=***&file_type=json");
        assertThat(ThrottledHttp.redact(null)).isNull();
    }
}
