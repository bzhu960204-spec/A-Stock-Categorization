package com.stockcard.controller;

import com.stockcard.entity.LiquidityManualSeries;
import com.stockcard.service.common.Freshness;
import com.stockcard.service.common.MarketDates;
import com.stockcard.service.common.ObservationInput;
import com.stockcard.service.common.SeriesCsv;
import com.stockcard.service.common.SeriesDownsampler;
import com.stockcard.service.common.SeriesPoint;
import com.stockcard.service.liquidity.LiquidityCalcService;
import com.stockcard.service.liquidity.LiquidityDashboardService;
import com.stockcard.service.liquidity.LiquidityManualService;
import com.stockcard.service.liquidity.LiquiditySource;
import com.stockcard.service.liquidity.LiquiditySyncService;
import com.stockcard.service.liquidity.LiquidityThresholdService;
import com.stockcard.service.liquidity.LiquidityWeeklyService;
import com.stockcard.service.liquidity.ThresholdRule;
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
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/liquidity")
@RequiredArgsConstructor
public class LiquidityController {

    private static final int MAX_SERIES = 12;
    private static final LocalDate SCATTER_START = LocalDate.of(2018, 4, 1);
    private static final LocalDate CSV_EARLIEST = LocalDate.of(2007, 1, 1);

    private final LiquidityManualService manualService;
    private final LiquidityCalcService calcService;
    private final LiquidityDashboardService dashboardService;
    private final LiquidityWeeklyService weeklyService;
    private final LiquiditySyncService syncService;
    private final LiquidityThresholdService thresholdService;
    private final Clock clock;

    // ---- catalog / dashboard / series ----

    @GetMapping("/catalog")
    public List<LiquidityManualService.CatalogEntry> catalog() {
        return manualService.catalog();
    }

    @GetMapping("/dashboard")
    public LiquidityDashboardService.Dashboard dashboard() {
        return dashboardService.dashboard();
    }

    /** Newest observation of every stored series and whether it is overdue (settings page freshness table). */
    @GetMapping("/freshness")
    public List<Freshness.Row> freshness() {
        return dashboardService.freshness();
    }

    /** GET /series?codes=A,B&from=&to= — {@code {"A": [["2026-11-19", 3.91], ...]}}; from defaults to one year ago; spans over 10 years are thinned. */
    @GetMapping("/series")
    public Map<String, List<Object[]>> series(
            @RequestParam String codes,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        Set<String> codeSet = parseCodes(codes);
        LocalDate end = to != null ? to : MarketDates.today(clock);
        LocalDate start = from != null ? from : end.minusYears(1);
        if (start.isAfter(end)) throw new IllegalArgumentException("from 不能晚于 to");

        Map<String, List<Object[]>> out = new LinkedHashMap<>();
        calcService.getSeries(codeSet, start, end).forEach((code, points) -> {
            List<Object[]> rows = new ArrayList<>(points.size());
            for (SeriesPoint p : SeriesDownsampler.downsample(points))
                rows.add(new Object[] {p.date().toString(), p.value()});
            out.put(code, rows);
        });
        return out;
    }

    /** GET /series.csv?codes=A,B&from=&to= — the same series as a wide CSV download, never thinned; {@code from} defaults to 2007. */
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
        List<SeriesCsv.Column> columns = new ArrayList<>();
        calcService.getSeries(codeSet, start, end).forEach((code, points) -> {
            String name = names.get(code);
            columns.add(new SeriesCsv.Column(name == null ? code : name + " [" + code + "]", points));
        });
        return SeriesCsv.download(SeriesCsv.write(columns), "liquidity-" + String.join("_", codeSet) + ".csv");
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

    @GetMapping("/scatter")
    public List<LiquidityCalcService.ScatterPoint> scatter(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from) {
        return calcService.scatter(from != null ? from : SCATTER_START, MarketDates.today(clock));
    }

    // ---- weekly report ----

    public record SnapshotRequest(@NotNull LocalDate weekEnd, String commentary) {}

    public record CommentaryRequest(String commentary) {}

    @GetMapping("/weekly")
    public LiquidityWeeklyService.WeeklyReport weekly(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekEnd) {
        return weeklyService.report(weekEnd);
    }

    @GetMapping("/weekly/snapshots")
    public List<LiquidityWeeklyService.SnapshotSummary> snapshots() {
        return weeklyService.listSnapshots();
    }

    @GetMapping("/weekly/snapshots/{id}")
    public LiquidityWeeklyService.SnapshotDetail snapshot(@PathVariable Long id) {
        return weeklyService.getSnapshot(id);
    }

    @PostMapping("/weekly/snapshots")
    public LiquidityWeeklyService.SnapshotDetail saveSnapshot(@Valid @RequestBody SnapshotRequest request) {
        return weeklyService.saveSnapshot(request.weekEnd(), request.commentary());
    }

    @PutMapping("/weekly/snapshots/{id}")
    public LiquidityWeeklyService.SnapshotDetail updateSnapshot(
            @PathVariable Long id, @RequestBody CommentaryRequest request) {
        return weeklyService.updateCommentary(id, request.commentary());
    }

    @DeleteMapping("/weekly/snapshots/{id}")
    public ResponseEntity<Void> deleteSnapshot(@PathVariable Long id) {
        weeklyService.deleteSnapshot(id);
        return ResponseEntity.noContent().build();
    }

    // ---- sync ----

    @PostMapping("/sync")
    public ResponseEntity<Map<String, String>> sync(
            @RequestParam(defaultValue = "INCREMENTAL") LiquiditySyncService.Mode mode,
            @RequestParam(required = false) LiquiditySource source) {
        String runId = syncService.triggerAsync(mode, source);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(Map.of("status", "started", "mode", mode.name(), "runId", runId));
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

    // ---- thresholds ----

    public record ThresholdRequest(
            @NotNull ThresholdRule.Direction direction,
            @NotNull Double yellow,
            @NotNull Double red,
            @NotNull Boolean enabled) {}

    @GetMapping("/thresholds")
    public List<LiquidityThresholdService.ThresholdView> thresholds() {
        return thresholdService.list();
    }

    @PutMapping("/thresholds/{code}")
    public ThresholdRule saveThreshold(@PathVariable String code, @Valid @RequestBody ThresholdRequest request) {
        return thresholdService.save(code, request.direction(), request.yellow(), request.red(), request.enabled());
    }

    @DeleteMapping("/thresholds/{code}")
    public ResponseEntity<Void> resetThreshold(@PathVariable String code) {
        thresholdService.reset(code);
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
    public List<LiquidityManualSeries> manualSeries() {
        return manualService.list();
    }

    @PostMapping("/manual-series")
    public LiquidityManualSeries createManualSeries(@Valid @RequestBody ManualSeriesRequest request) {
        return manualService.create(request.code(), request.name(), request.unit(), request.description());
    }

    @DeleteMapping("/manual-series/{code}")
    public ResponseEntity<Void> deleteManualSeries(@PathVariable String code) {
        manualService.delete(code);
        return ResponseEntity.noContent().build();
    }

    /** Body: {@code {"date": "2026-11-19", "value": 257}} or an array of such objects. Same date overwrites. */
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
