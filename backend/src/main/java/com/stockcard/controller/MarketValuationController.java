package com.stockcard.controller;

import com.stockcard.entity.MvAlert;
import com.stockcard.entity.MvAlertRule;
import com.stockcard.entity.MvFactsetReport;
import com.stockcard.entity.MvManualSeries;
import com.stockcard.repository.MvFactsetReportRepository;
import com.stockcard.service.common.Freshness;
import com.stockcard.service.common.MarketDates;
import com.stockcard.service.common.ObservationInput;
import com.stockcard.service.common.SeriesCsv;
import com.stockcard.service.common.SeriesDownsampler;
import com.stockcard.service.common.SeriesPoint;
import com.stockcard.service.marketvaluation.FetchMode;
import com.stockcard.service.marketvaluation.MvAlertService;
import com.stockcard.service.marketvaluation.MvCalcService;
import com.stockcard.service.marketvaluation.MvDashboardService;
import com.stockcard.service.marketvaluation.MvDecompositionService;
import com.stockcard.service.marketvaluation.MvHistoryService;
import com.stockcard.service.marketvaluation.MvManualService;
import com.stockcard.service.marketvaluation.MvMarketService;
import com.stockcard.service.marketvaluation.MvSource;
import com.stockcard.service.marketvaluation.MvStatsService;
import com.stockcard.service.marketvaluation.MvSyncService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/market-valuation")
@RequiredArgsConstructor
public class MarketValuationController {

    private static final int MAX_SERIES = 12;
    private static final int MAX_REPORTS = 200;
    private static final LocalDate CSV_EARLIEST = LocalDate.of(1800, 1, 1);

    private final MvManualService manualService;
    private final MvCalcService calcService;
    private final MvStatsService statsService;
    private final MvDashboardService dashboardService;
    private final MvMarketService marketService;
    private final MvDecompositionService decompositionService;
    private final MvHistoryService historyService;
    private final MvAlertService alertService;
    private final MvSyncService syncService;
    private final MvFactsetReportRepository factsetRepo;
    private final Clock clock;

    // ---- catalog / dashboard / series ----

    @GetMapping("/catalog")
    public List<MvManualService.CatalogEntry> catalog() {
        return manualService.catalog();
    }

    @GetMapping("/dashboard")
    public MvDashboardService.Dashboard dashboard(@RequestParam(required = false) String window) {
        return dashboardService.dashboard(window);
    }

    /** GET /temperature?window=&sample=own|common — the thermometer alone; {@code common} ranks all components over a shared period (V-D1). */
    @GetMapping("/temperature")
    public MvStatsService.Temperature temperature(
            @RequestParam(required = false) String window, @RequestParam(defaultValue = "own") String sample) {
        if (!sample.equals("own") && !sample.equals("common"))
            throw new IllegalArgumentException("sample 必须是 own 或 common");
        return dashboardService.temperature(window, sample.equals("common"));
    }

    /** GET /temperature/history?window= — month-end thermometer readings since 1990 and the forward returns by band (V-U3). */
    @GetMapping("/temperature/history")
    public MvHistoryService.TemperatureHistory temperatureHistory(@RequestParam(required = false) String window) {
        return historyService.temperatureHistory(window);
    }

    /** GET /implied-return — the CAPE-implied 10-year return (earnings yield and historical regression). */
    @GetMapping("/implied-return")
    public MvHistoryService.ImpliedReturn impliedReturn() {
        return historyService.impliedReturn();
    }

    /** Newest observation of every stored series and whether it is overdue (settings page freshness table). */
    @GetMapping("/freshness")
    public List<Freshness.Row> freshness() {
        return dashboardService.freshness();
    }

    /**
     * GET /series?codes=A,B&from=&to=&window= — {@code {"series": {"A": [["2026-11-20", 36.44], ...]}, "stats": {"A": {...}}}};
     * {@code from} defaults to ten years ago, {@code stats} (ranked against the code's history baseline) only when {@code window} is given.
     * Spans over 10 years are thinned to weekly / monthly points; the stats always use the full series.
     */
    @GetMapping("/series")
    public Map<String, Object> series(
            @RequestParam String codes,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String window) {
        Set<String> codeSet = parseCodes(codes);
        LocalDate end = to != null ? to : MarketDates.today(clock);
        LocalDate start = from != null ? from : end.minusYears(10);
        if (start.isAfter(end)) throw new IllegalArgumentException("from 不能晚于 to");
        MvStatsService.Window win = window == null || window.isBlank() ? null : MvStatsService.Window.parse(window);

        MvCalcService.Session session = calcService.session();
        Map<String, List<Object[]>> series = new LinkedHashMap<>();
        Map<String, MvStatsService.Stats> stats = new LinkedHashMap<>();
        for (String code : codeSet) {
            List<SeriesPoint> points = session.get(code, start).stream()
                    .filter(p -> !p.date().isAfter(end))
                    .toList();
            List<Object[]> rows = new ArrayList<>(points.size());
            for (SeriesPoint p : SeriesDownsampler.downsample(points))
                rows.add(new Object[] {p.date().toString(), p.value()});
            series.put(code, rows);
            if (win != null) {
                SeriesPoint last = MvCalcService.last(points);
                stats.put(code, last == null ? null : statsService.statsFor(session, code, last.date(), win));
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("series", series);
        if (win != null) out.put("stats", stats);
        return out;
    }

    /**
     * GET /series.csv?codes=A,B&from=&to= — the same series as a wide CSV download, never thinned; {@code from} defaults to the
     * earliest data.
     */
    @GetMapping("/series.csv")
    public ResponseEntity<byte[]> seriesCsv(
            @RequestParam String codes,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        Set<String> codeSet = parseCodes(codes);
        LocalDate end = to != null ? to : MarketDates.today(clock);
        LocalDate start = from != null ? from : CSV_EARLIEST;
        if (start.isAfter(end)) throw new IllegalArgumentException("from 不能晚于 to");
        Map<String, String> names = new LinkedHashMap<>();
        manualService.catalog().forEach(e -> names.put(e.code(), e.name()));
        MvCalcService.Session session = calcService.session();
        List<SeriesCsv.Column> columns = new ArrayList<>();
        for (String code : codeSet) {
            List<SeriesPoint> points = session.get(code, start).stream()
                    .filter(p -> !p.date().isAfter(end))
                    .toList();
            String name = names.get(code);
            columns.add(new SeriesCsv.Column(name == null ? code : name + " [" + code + "]", points));
        }
        return SeriesCsv.download(SeriesCsv.write(columns), "market-valuation-" + String.join("_", codeSet) + ".csv");
    }

    private static Set<String> parseCodes(String codes) {
        Set<String> codeSet = new LinkedHashSet<>(Arrays.stream(codes.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList());
        if (codeSet.isEmpty()) throw new IllegalArgumentException("codes 不能为空");
        if (codeSet.size() > MAX_SERIES) throw new IllegalArgumentException("codes 最多 " + MAX_SERIES + " 个");
        return codeSet;
    }

    /** Every market row carries all its z-score windows, so the page picks the window itself. */
    @GetMapping("/markets")
    public List<MvMarketService.MarketRow> markets() {
        return marketService.markets();
    }

    @GetMapping("/decomposition")
    public List<MvDecompositionService.Row> decomposition() {
        return decompositionService.decomposition();
    }

    @GetMapping("/scatter/pb-roe")
    public List<MvMarketService.ScatterPoint> scatter() {
        return marketService.scatterPbRoe();
    }

    // ---- sync ----

    @PostMapping("/sync")
    public ResponseEntity<Map<String, String>> sync(
            @RequestParam(defaultValue = "INCREMENTAL") FetchMode mode,
            @RequestParam(required = false) MvSource source) {
        String runId = syncService.triggerAsync(mode, source);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(Map.of("status", "started", "mode", mode.name(), "runId", runId));
    }

    @PostMapping("/refresh-if-stale")
    public MvSyncService.RefreshResult refreshIfStale() {
        return syncService.refreshIfStale();
    }

    @GetMapping("/sync/status")
    public Map<String, Object> syncStatus() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("running", syncService.isRunning());
        status.put("current", syncService.currentProgress());
        status.put("lastLogs", syncService.recentLogs());
        // C3: the run in progress, otherwise the last one, with every source's outcome (null before the first run with
        // an id).
        status.put("run", syncService.currentRun());
        return status;
    }

    @GetMapping("/factset/reports")
    public Map<String, Object> factsetReports(@RequestParam(defaultValue = "30") int limit) {
        if (limit < 1 || limit > MAX_REPORTS)
            throw new IllegalArgumentException("limit 必须在 1 到 " + MAX_REPORTS + " 之间");
        List<MvFactsetReport> reports = factsetRepo.findAllByOrderByWeekFridayDesc(PageRequest.of(0, limit));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("reports", reports);
        out.putAll(syncService.factsetProgress());
        out.put("fieldStats", syncService.factsetFieldStats());
        return out;
    }

    @PostMapping("/factset/reports/{weekFriday}/retry")
    public ResponseEntity<Map<String, String>> retryFactsetWeek(
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekFriday) {
        String runId = syncService.retryFactsetWeek(weekFriday);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of("status", "started", "runId", runId));
    }

    /** Body: {@code {"forwardPe": 17.1, "reportDate": "2026-11-20"}} (reportDate optional) — the manual fallback of one week (V-U6). */
    public record FactsetManualRequest(@NotNull Double forwardPe, LocalDate reportDate) {}

    @PutMapping("/factset/reports/{weekFriday}/manual")
    public MvFactsetReport saveFactsetManual(
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekFriday,
            @Valid @RequestBody FactsetManualRequest request) {
        return syncService.saveFactsetManual(weekFriday, request.forwardPe(), request.reportDate());
    }

    // ---- alerts (stage 5) ----

    @GetMapping("/alerts")
    public List<MvAlert> alerts(
            @RequestParam(defaultValue = "false") boolean unreadOnly, @RequestParam(defaultValue = "50") int limit) {
        return alertService.alerts(unreadOnly, limit);
    }

    @GetMapping("/alerts/unread-count")
    public Map<String, Long> unreadAlertCount() {
        return Map.of("count", alertService.unreadCount());
    }

    @PostMapping("/alerts/{id}/ack")
    public ResponseEntity<Void> ackAlert(@PathVariable Long id) {
        alertService.acknowledge(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/alerts/ack-all")
    public Map<String, Integer> ackAllAlerts() {
        return Map.of("acknowledged", alertService.acknowledgeAll());
    }

    @GetMapping("/alert-rules")
    public List<MvAlertService.RuleView> alertRules() {
        return alertService.rules();
    }

    public record AlertRuleRequest(
            @NotNull String seriesCode,
            @NotNull String ruleType,
            @NotNull Double threshold,
            Double hysteresis) {}

    @PostMapping("/alert-rules")
    public MvAlertRule createAlertRule(@Valid @RequestBody AlertRuleRequest request) {
        return alertService.create(request.seriesCode(), request.ruleType(), request.threshold(), request.hysteresis());
    }

    public record AlertRuleUpdate(Boolean enabled, Double threshold, Double hysteresis) {}

    @PutMapping("/alert-rules/{id}")
    public MvAlertRule updateAlertRule(@PathVariable Long id, @RequestBody AlertRuleUpdate request) {
        return alertService.update(id, request.enabled(), request.threshold(), request.hysteresis());
    }

    @DeleteMapping("/alert-rules/{id}")
    public ResponseEntity<Void> deleteAlertRule(@PathVariable Long id) {
        alertService.delete(id);
        return ResponseEntity.noContent().build();
    }

    // ---- manual series ----

    /** GET /observations?code=&limit= ? the newest stored observations, newest first ({@code [["2026-11-20", 14.9], ...]}). */
    @GetMapping("/observations")
    public List<Object[]> observations(@RequestParam String code, @RequestParam(defaultValue = "20") int limit) {
        return manualService.latestObservations(code, limit);
    }

    public record ManualSeriesRequest(
            @NotNull String code,
            @NotNull String name,
            @NotNull String unit,
            String description) {}

    @GetMapping("/manual-series")
    public List<MvManualSeries> manualSeries() {
        return manualService.list();
    }

    @PostMapping("/manual-series")
    public MvManualSeries createManualSeries(@Valid @RequestBody ManualSeriesRequest request) {
        return manualService.create(request.code(), request.name(), request.unit(), request.description());
    }

    @DeleteMapping("/manual-series/{code}")
    public ResponseEntity<Void> deleteManualSeries(@PathVariable String code) {
        manualService.delete(code);
        return ResponseEntity.noContent().build();
    }

    public record PinRequest(@NotNull Boolean pinned) {}

    /** Body: {@code {"pinned": true}} — shows the series as a card on the overview (V-U5). */
    @PutMapping("/manual-series/{code}/pinned")
    public MvManualSeries pinManualSeries(@PathVariable String code, @Valid @RequestBody PinRequest request) {
        return manualService.setPinned(code, request.pinned());
    }

    /** Body: {@code {"date": "2026-11-20", "value": 14.9}} or an array of such objects. Same date overwrites. */
    @PostMapping("/manual-series/{code}/observations")
    public Map<String, Integer> saveObservations(@PathVariable String code, @RequestBody JsonNode body) {
        // "Today" is the user's (server's) date, which is never behind the US date.
        return Map.of(
                "saved", manualService.upsertObservations(code, ObservationInput.parse(body, LocalDate.now(clock))));
    }

    @DeleteMapping("/manual-series/{code}/observations/{date}")
    public ResponseEntity<Void> deleteObservation(
            @PathVariable String code, @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        manualService.deleteObservation(code, date);
        return ResponseEntity.noContent().build();
    }
}
