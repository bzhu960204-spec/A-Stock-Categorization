package com.stockcard.controller;

import com.stockcard.service.net.ProxyProbeService;
import com.stockcard.service.net.ProxySettingsService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Per-data-source HTTP proxy settings (首页 ⚙ → 网络代理). Changes apply to the next outgoing request, no restart needed. */
@RestController
@RequestMapping("/api/config/proxy")
public class ProxyController {

    public record SaveRequest(boolean enabled, String address, List<String> proxiedSources) {}

    public record TestRequest(String address) {}

    private final ProxySettingsService settings;
    private final ProxyProbeService probe;

    public ProxyController(ProxySettingsService settings, ProxyProbeService probe) {
        this.settings = settings;
        this.probe = probe;
    }

    @GetMapping
    public ProxySettingsService.SettingsView get() {
        return settings.settings();
    }

    @PutMapping
    public ProxySettingsService.SettingsView save(@RequestBody SaveRequest body) {
        return settings.save(body.enabled(), body.address(), body.proxiedSources());
    }

    /** Probes every source directly and through {@code address} (the address being edited, not necessarily the saved one). */
    @PostMapping("/test")
    public List<ProxyProbeService.Result> test(@RequestBody TestRequest body) {
        return probe.probe(body == null ? null : body.address());
    }
}
