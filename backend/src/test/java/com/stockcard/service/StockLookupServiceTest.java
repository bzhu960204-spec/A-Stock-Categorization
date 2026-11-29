package com.stockcard.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.URI;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** The request each lookup sends: same Accept / auth headers as under RestTemplate, and the encoded query is not encoded twice. */
class StockLookupServiceTest {

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server =
            MockRestServiceServer.bindTo(builder).build();
    private final AppConfigService config = mock(AppConfigService.class);
    private final StockLookupService service = new StockLookupService(config, builder.build());

    @Test
    void eastMoneySuggestAcceptsJsonAndKeepsTheEncodedKeyword() {
        ReflectionTestUtils.setField(service, "eastMoneyToken", "T0K");
        server.expect(
                        requestTo(
                                URI.create(
                                        "https://searchapi.eastmoney.com/api/suggest/get?input=%E8%85%BE%E8%AE%AF&type=14&token=T0K&count=5")))
                .andExpect(header("Accept", "application/json, application/*+json"))
                .andRespond(withSuccess(
                        "{\"QuotationCodeTable\":{\"Data\":[{\"Code\":\"00700\",\"Name\":\"腾讯控股\"}]}}",
                        MediaType.APPLICATION_JSON));

        assertThat(service.suggest("腾讯", 5)).containsExactly(Map.of("code", "00700", "name", "腾讯控股"));
        server.verify();
    }

    @Test
    void secTickersAreFetchedWithTheSecHeaders() {
        server.expect(requestTo("https://www.sec.gov/files/company_tickers.json"))
                .andExpect(header("User-Agent", "StockInfoApp/1.0 (stock-info@example.com)"))
                .andExpect(header("Accept", "application/json"))
                .andRespond(withSuccess(
                        "{\"0\":{\"ticker\":\"nvda\",\"title\":\"NVIDIA CORP\"}}", MediaType.APPLICATION_JSON));

        assertThat(service.lookupUs("NVDA")).isEqualTo(Map.of("code", "NVDA", "name", "NVIDIA CORP"));
        server.verify();
    }

    @Test
    void twelveDataKeyGoesInTheAuthorizationHeader() {
        when(config.resolveTwelveDataApiKey()).thenReturn("K3Y");
        server.expect(requestTo(URI.create(
                        "https://api.twelvedata.com/symbol_search?symbol=Sony+Group&exchange=JPX&outputsize=3")))
                .andExpect(header("Authorization", "apikey K3Y"))
                .andExpect(header("Accept", "application/json, application/*+json"))
                .andRespond(withSuccess(
                        "{\"data\":[{\"symbol\":\"6758\",\"instrument_name\":\"Sony Group\",\"exchange\":\"JPX\"}]}",
                        MediaType.APPLICATION_JSON));

        List<Map<String, String>> out = service.suggestGlobal("Sony Group", "jp", 3);

        assertThat(out).containsExactly(Map.of("code", "6758", "name", "Sony Group", "exchange", "JPX"));
        server.verify();
    }
}
