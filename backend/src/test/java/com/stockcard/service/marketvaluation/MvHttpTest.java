package com.stockcard.service.marketvaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.URI;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

class MvHttpTest {

    private static final URI FACTSET = FactsetClient.uriOf("EarningsInsight_112026.pdf");
    private static final URI MULTPL = URI.create("https://www.multpl.com/shiller-pe/table/by-month");

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server =
            MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
    private final RestClient restClient = builder.build();

    @Test
    void factsetHasItsOwnLongerIntervalWhileOtherHostsUseTheDefault() {
        server.expect(times(2), requestTo(FACTSET)).andRespond(withSuccess(new byte[] {1}, MediaType.APPLICATION_PDF));
        server.expect(times(2), requestTo(MULTPL.toString())).andRespond(withSuccess("x", MediaType.TEXT_HTML));
        MvHttp http = new MvHttp(restClient, new ObjectMapper(), 0, 0, 20, 200);

        long start = System.nanoTime();
        http.getText(MULTPL);
        http.getText(MULTPL);
        long multplMs = (System.nanoTime() - start) / 1_000_000;
        start = System.nanoTime();
        http.getBytes(FACTSET);
        http.getBytes(FACTSET);
        long factsetMs = (System.nanoTime() - start) / 1_000_000;

        assertThat(multplMs).isLessThan(190);
        assertThat(factsetMs).isGreaterThanOrEqualTo(190);
        server.verify();
    }

    @Test
    void aMissingFactsetFileIsNullAtOnceButAServerErrorIsRetried() {
        server.expect(times(1), requestTo(FACTSET)).andRespond(withStatus(HttpStatus.NOT_FOUND));
        MvHttp http = new MvHttp(restClient, new ObjectMapper(), 2, 0, 0, 0);

        assertThat(http.getBytesOrNull(FACTSET)).isNull();
        server.verify();

        RestClient.Builder flakyBuilder = RestClient.builder();
        MockRestServiceServer flaky = MockRestServiceServer.bindTo(flakyBuilder).build();
        flaky.expect(requestTo(FACTSET)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        flaky.expect(requestTo(FACTSET)).andRespond(withSuccess(new byte[] {7}, MediaType.APPLICATION_PDF));
        assertThat(new MvHttp(flakyBuilder.build(), new ObjectMapper(), 2, 0, 0, 0).getBytesOrNull(FACTSET))
                .containsExactly(7);
        flaky.verify();
    }
}
