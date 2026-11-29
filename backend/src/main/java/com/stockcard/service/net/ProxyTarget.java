package com.stockcard.service.net;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Every external host the app talks to, grouped by the data source the user recognises. The proxy settings are kept per source;
 * a request to a host that matches no source always goes direct.
 */
public enum ProxyTarget {
    YAHOO(
            "Yahoo 行情",
            "美股估值",
            List.of("finance.yahoo.com"),
            "https://query1.finance.yahoo.com/v8/finance/chart/%5EGSPC?range=1d&interval=1d",
            true),
    MULTPL("multpl", "美股估值", List.of("multpl.com"), "https://www.multpl.com/shiller-pe", false),
    SHILLER("Shiller 数据", "美股估值", List.of("shillerdata.com", "wsimg.com"), "https://shillerdata.com/", false),
    WPR("worldperatio", "美股估值", List.of("worldperatio.com"), "https://worldperatio.com/", false),
    FACTSET("FactSet", "美股估值", List.of("factset.com"), "https://advantage.factset.com/", false),
    FRED(
            "FRED",
            "流动性 / 估值",
            List.of("stlouisfed.org"),
            "https://api.stlouisfed.org/fred/series?series_id=GDP&file_type=json",
            false),
    NYFED(
            "纽约联储",
            "美元流动性",
            List.of("newyorkfed.org"),
            "https://markets.newyorkfed.org/api/rates/secured/sofr/last/1.json",
            false),
    TREASURY(
            "美国财政部",
            "美元流动性",
            List.of("treasury.gov"),
            "https://api.fiscaldata.treasury.gov/services/api/fiscal_service/v1/accounting/dts/operating_cash_balance?page%5Bsize%5D=1",
            false),
    FEDTEXT(
            "联储文本",
            "美元流动性",
            List.of("federalreserve.gov"),
            "https://www.federalreserve.gov/feeds/press_monetary.xml",
            false),
    NASDAQ(
            "Nasdaq 财报日历",
            "财报日历",
            List.of("nasdaq.com"),
            "https://api.nasdaq.com/api/calendar/earnings?date=2026-01-02",
            false),
    SEC("SEC 代码表", "个股搜索", List.of("sec.gov"), "https://www.sec.gov/files/company_tickers.json", false),
    TWELVEDATA(
            "Twelve Data",
            "个股搜索",
            List.of("twelvedata.com"),
            "https://api.twelvedata.com/symbol_search?symbol=AAPL",
            false),
    EASTMONEY(
            "东方财富",
            "个股搜索",
            List.of("eastmoney.com"),
            "https://searchapi.eastmoney.com/api/suggest/get?input=600519&type=14",
            false);

    private final String label;
    private final String group;
    private final List<String> hostSuffixes;
    private final String probeUrl;
    private final boolean proxiedByDefault;

    ProxyTarget(String label, String group, List<String> hostSuffixes, String probeUrl, boolean proxiedByDefault) {
        this.label = label;
        this.group = group;
        this.hostSuffixes = hostSuffixes;
        this.probeUrl = probeUrl;
        this.proxiedByDefault = proxiedByDefault;
    }

    public String label() {
        return label;
    }

    public String group() {
        return group;
    }

    public List<String> hostSuffixes() {
        return hostSuffixes;
    }

    public String probeUrl() {
        return probeUrl;
    }

    public boolean proxiedByDefault() {
        return proxiedByDefault;
    }

    /** The User-Agent the app itself sends to this source, when it differs from a browser one (SEC rejects browser agents). */
    public String probeUserAgent() {
        return this == SEC ? "StockInfoApp/1.0 (stock-info@example.com)" : null;
    }

    /** The source a host belongs to: the host equals a suffix or ends with "." + suffix (case-insensitive). */
    public static Optional<ProxyTarget> forHost(String host) {
        if (host == null || host.isBlank()) return Optional.empty();
        String h = host.toLowerCase(Locale.ROOT);
        for (ProxyTarget t : values()) {
            for (String suffix : t.hostSuffixes) {
                if (h.equals(suffix) || h.endsWith("." + suffix)) return Optional.of(t);
            }
        }
        return Optional.empty();
    }

    /** The sources the old {@code app.market-valuation.proxy} setting used to route (the whole market valuation module). */
    static List<ProxyTarget> legacyMarketValuation() {
        return List.of(YAHOO, MULTPL, SHILLER, WPR, FACTSET);
    }
}
