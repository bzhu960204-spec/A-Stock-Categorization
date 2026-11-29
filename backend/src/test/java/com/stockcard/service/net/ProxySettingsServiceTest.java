package com.stockcard.service.net;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.stockcard.repository.AppSettingRepository;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

@DataJpaTest
class ProxySettingsServiceTest {

    @Autowired
    AppSettingRepository settingRepo;

    private static int port(Proxy p) {
        return ((InetSocketAddress) p.address()).getPort();
    }

    @Test
    void onlyTheHostsOfRoutedSourcesGoThroughTheProxyAndChangesApplyImmediately() {
        ProxySettingsService service = new ProxySettingsService(settingRepo, "");
        assertThat(service.proxyFor("query1.finance.yahoo.com")).isEqualTo(Proxy.NO_PROXY); // nothing configured yet

        service.save(true, "http://127.0.0.1:7890/", List.of("YAHOO", "nasdaq"));

        assertThat(port(service.proxyFor("query1.finance.yahoo.com"))).isEqualTo(7890);
        assertThat(port(service.proxyFor("API.NASDAQ.COM"))).isEqualTo(7890);
        assertThat(service.proxyFor("api.stlouisfed.org")).isEqualTo(Proxy.NO_PROXY);
        assertThat(service.proxyFor("example.org")).isEqualTo(Proxy.NO_PROXY);
        assertThat(service.settings().address()).isEqualTo("127.0.0.1:7890");
        assertThat(service.settings().source()).isEqualTo(ProxySettingsService.Source.DATABASE);

        service.save(false, "127.0.0.1:7890", List.of("YAHOO"));
        assertThat(service.proxyFor("query1.finance.yahoo.com")).isEqualTo(Proxy.NO_PROXY); // switched off, routes kept
        assertThat(service.settings().targets())
                .filteredOn(ProxySettingsService.TargetView::viaProxy)
                .extracting(ProxySettingsService.TargetView::id)
                .containsExactly("YAHOO");
    }

    @Test
    void theLegacyEnvironmentProxyRoutesTheMarketValuationSourcesUntilSomethingIsSaved() {
        ProxySettingsService service = new ProxySettingsService(settingRepo, "127.0.0.1:7890");

        assertThat(service.settings().source()).isEqualTo(ProxySettingsService.Source.ENVIRONMENT);
        assertThat(port(service.proxyFor("www.multpl.com"))).isEqualTo(7890);
        assertThat(service.proxyFor("markets.newyorkfed.org")).isEqualTo(Proxy.NO_PROXY);
    }

    @Test
    void invalidInputIsRejected() {
        ProxySettingsService service = new ProxySettingsService(settingRepo, "");

        assertThatThrownBy(() -> service.save(true, "", List.of())).hasMessageContaining("代理地址");
        assertThatThrownBy(() -> service.save(true, "127.0.0.1", List.of())).hasMessageContaining("host:port");
        assertThatThrownBy(() -> service.save(true, "127.0.0.1:70000", List.of()))
                .hasMessageContaining("端口");
        assertThatThrownBy(() -> service.save(true, "127.0.0.1:7890", List.of("NOPE")))
                .hasMessageContaining("NOPE");
    }

    @Test
    void hostsMatchOnWholeDomainLabelsOnly() {
        assertThat(ProxyTarget.forHost("img1.wsimg.com")).contains(ProxyTarget.SHILLER);
        assertThat(ProxyTarget.forHost("multpl.com")).contains(ProxyTarget.MULTPL);
        assertThat(ProxyTarget.forHost("notmultpl.com")).isEmpty();
    }

    @Test
    void probeRecommendsDirectFirstThenProxy() {
        ProxyProbeService.Attempt ok = new ProxyProbeService.Attempt(true, 200, null, 10);
        ProxyProbeService.Attempt blocked = new ProxyProbeService.Attempt(false, 403, "HTTP 403", 10);

        assertThat(ProxyProbeService.recommend(ok, blocked)).isEqualTo(ProxyProbeService.Recommendation.DIRECT);
        assertThat(ProxyProbeService.recommend(blocked, ok)).isEqualTo(ProxyProbeService.Recommendation.PROXY);
        assertThat(ProxyProbeService.recommend(blocked, null)).isEqualTo(ProxyProbeService.Recommendation.UNREACHABLE);
        assertThat(ProxyProbeService.reachable(401)).isTrue(); // FRED without a key: the host works
        assertThat(ProxyProbeService.reachable(403)).isFalse();
    }
}
