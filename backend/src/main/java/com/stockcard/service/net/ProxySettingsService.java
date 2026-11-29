package com.stockcard.service.net;

import com.stockcard.entity.AppSetting;
import com.stockcard.repository.AppSettingRepository;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The HTTP proxy used for external data sources and which sources go through it. Saved in {@code app_settings} from the UI and
 * read on every outgoing request (from an in-memory snapshot), so a change applies immediately without a restart.
 * Without saved settings the legacy {@code app.market-valuation.proxy} (env {@code MARKET_VALUATION_PROXY}) still works as before.
 */
@Service
public class ProxySettingsService {

    public enum Source {
        DATABASE,
        ENVIRONMENT,
        NONE
    }

    public record TargetView(String id, String label, String group, List<String> hosts, boolean viaProxy) {}

    public record SettingsView(boolean enabled, String address, Source source, List<TargetView> targets) {}

    /** What every request reads: null proxy = everything direct. */
    record Snapshot(Proxy proxy, Set<ProxyTarget> routed) {
        Proxy proxyFor(String host) {
            if (proxy == null) return Proxy.NO_PROXY;
            return ProxyTarget.forHost(host)
                    .filter(routed::contains)
                    .map(t -> proxy)
                    .orElse(Proxy.NO_PROXY);
        }
    }

    static final String KEY_ENABLED = "proxy.enabled";
    static final String KEY_ADDRESS = "proxy.address";
    static final String KEY_ROUTES = "proxy.routes";
    private static final Pattern ADDRESS =
            Pattern.compile("^(?:https?://)?([A-Za-z0-9.\\-]+|\\[[0-9A-Fa-f:]+]):(\\d{1,5})/?$");

    private final AppSettingRepository settingRepo;
    private final String legacyAddress;
    private volatile Snapshot snapshot;

    public ProxySettingsService(
            AppSettingRepository settingRepo, @Value("${app.market-valuation.proxy:}") String legacyAddress) {
        this.settingRepo = settingRepo;
        this.legacyAddress = legacyAddress == null ? "" : legacyAddress.trim();
    }

    /** The proxy for one outgoing request; {@link Proxy#NO_PROXY} when the host's source is not routed or the proxy is off. */
    public Proxy proxyFor(String host) {
        return current().proxyFor(host);
    }

    public SettingsView settings() {
        boolean saved = settingRepo.existsById(KEY_ADDRESS);
        String address = saved ? saved(KEY_ADDRESS).orElse("") : legacyAddress;
        Source source = saved ? Source.DATABASE : legacyAddress.isEmpty() ? Source.NONE : Source.ENVIRONMENT;
        Set<ProxyTarget> routed = routes();
        List<TargetView> targets = Arrays.stream(ProxyTarget.values())
                .map(t -> new TargetView(t.name(), t.label(), t.group(), t.hostSuffixes(), routed.contains(t)))
                .toList();
        return new SettingsView(enabled(), address, source, targets);
    }

    /** Saves the whole configuration; an enabled proxy needs a valid {@code host:port}. Unknown source ids are rejected. */
    @Transactional
    public SettingsView save(boolean enabled, String address, List<String> routedIds) {
        String normalized = normalizeAddress(address);
        if (enabled && normalized.isEmpty()) throw new IllegalArgumentException("启用代理时必须填写代理地址（host:port）");
        Set<ProxyTarget> routed = EnumSet.noneOf(ProxyTarget.class);
        for (String id : routedIds == null ? List.<String>of() : routedIds) {
            try {
                routed.add(ProxyTarget.valueOf(id.trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("未知数据源：" + id);
            }
        }
        settingRepo.save(new AppSetting(KEY_ENABLED, String.valueOf(enabled)));
        settingRepo.save(new AppSetting(KEY_ADDRESS, normalized));
        settingRepo.save(
                new AppSetting(KEY_ROUTES, routed.stream().map(Enum::name).collect(Collectors.joining(","))));
        snapshot = null;
        return settings();
    }

    /** "127.0.0.1:7890" from "127.0.0.1:7890", "http://127.0.0.1:7890/" or blank (""); anything else is rejected. */
    static String normalizeAddress(String address) {
        if (address == null || address.isBlank()) return "";
        Matcher m = ADDRESS.matcher(address.trim());
        if (!m.matches()) throw new IllegalArgumentException("代理地址格式应为 host:port，例如 127.0.0.1:7890");
        int port = Integer.parseInt(m.group(2));
        if (port < 1 || port > 65535) throw new IllegalArgumentException("代理端口必须在 1–65535 之间");
        return m.group(1) + ":" + port;
    }

    static Proxy toProxy(String address) {
        if (address == null || address.isBlank()) return null;
        int colon = address.lastIndexOf(':');
        String host = address.substring(0, colon).replace("[", "").replace("]", "");
        return new Proxy(Proxy.Type.HTTP, new InetSocketAddress(host, Integer.parseInt(address.substring(colon + 1))));
    }

    private Snapshot current() {
        Snapshot s = snapshot;
        if (s == null) {
            SettingsView view = settings();
            Proxy proxy = view.enabled() ? toProxy(view.address()) : null;
            s = new Snapshot(proxy, routes());
            snapshot = s;
        }
        return s;
    }

    private boolean enabled() {
        return saved(KEY_ENABLED).map(Boolean::parseBoolean).orElse(!legacyAddress.isEmpty());
    }

    /** Saved routes; before anything is saved: the legacy module-wide routing when the env proxy is set, else the per-source defaults. */
    private Set<ProxyTarget> routes() {
        Optional<AppSetting> row = settingRepo.findById(KEY_ROUTES);
        if (row.isPresent()) {
            String value = row.get().getValue() == null ? "" : row.get().getValue();
            Set<ProxyTarget> out = EnumSet.noneOf(ProxyTarget.class);
            for (String id : value.split(",")) {
                if (id.isBlank()) continue;
                try {
                    out.add(ProxyTarget.valueOf(id.trim()));
                } catch (IllegalArgumentException ignored) {
                    // a source removed from the code since it was saved
                }
            }
            return out;
        }
        if (!legacyAddress.isEmpty()) return EnumSet.copyOf(ProxyTarget.legacyMarketValuation());
        Set<ProxyTarget> defaults = EnumSet.noneOf(ProxyTarget.class);
        for (ProxyTarget t : ProxyTarget.values()) if (t.proxiedByDefault()) defaults.add(t);
        return defaults;
    }

    private Optional<String> saved(String key) {
        return settingRepo.findById(key).map(AppSetting::getValue);
    }
}
