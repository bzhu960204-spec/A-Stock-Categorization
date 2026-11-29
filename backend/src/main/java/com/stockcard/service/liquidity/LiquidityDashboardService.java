package com.stockcard.service.liquidity;

import com.stockcard.entity.LiquidityManualSeries;
import com.stockcard.repository.LiquidityObservationRepository;
import com.stockcard.service.AppConfigService;
import com.stockcard.service.common.ChangeBasis;
import com.stockcard.service.common.ChangeBasis.Cadence;
import com.stockcard.service.common.Freshness;
import com.stockcard.service.common.MarketDates;
import com.stockcard.service.common.SeriesPoint;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/** Assembles the overview page: one card per core indicator plus the data-source health (design §5.7 /dashboard). */
@Service
public class LiquidityDashboardService {

    /**
     * One indicator card. {@code prev} is the point {@code change} is measured against and {@code changeBasis} says how far back
     * it is (C10); {@code rule} is the traffic-light rule (null when the indicator is only observed); {@code freshness} is null
     * without data. {@code frequency}, {@code sources} and {@code description} feed the ⓘ popover (C9). {@code warning} is a data
     * consistency problem of the card's inputs (L-D7), null when there is none.
     */
    public record Card(
            String code,
            String name,
            String unit,
            int row,
            SeriesPoint latest,
            SeriesPoint prev,
            Double change,
            ChangeBasis changeBasis,
            LiquidityStatus status,
            LiquidityStatus prevStatus,
            ThresholdRule rule,
            List<SeriesPoint> spark,
            boolean needsFredKey,
            Freshness freshness,
            String frequency,
            List<String> sources,
            String description,
            String warning) {

        public Card withWarning(String text) {
            return new Card(
                    code,
                    name,
                    unit,
                    row,
                    latest,
                    prev,
                    change,
                    changeBasis,
                    status,
                    prevStatus,
                    rule,
                    spark,
                    needsFredKey,
                    freshness,
                    frequency,
                    sources,
                    description,
                    text);
        }
    }

    /** {@code warnings}: data consistency problems shown above the cards (L-D7). */
    public record Dashboard(
            LocalDate asOf,
            LiquidityStatus overallStatus,
            List<Card> cards,
            List<LiquiditySyncService.SourceStatus> sources,
            boolean fredConfigured,
            boolean syncRunning,
            long observationCount,
            List<String> warnings) {}

    /** Derived series computed against IORB, which carry the IORB / FFTR cross-check warning. */
    public static boolean usesIorb(String code) {
        return LiquiditySeries.find(code)
                .map(s -> s.dependencies().contains("IORB"))
                .orElse(false);
    }

    /** The five indicators that make up the overall status (design §3.4). */
    static final Set<String> OVERALL_CODES = Set.of("SOFR_IORB", "TGCR_IORB", "SOFR99_IORB", "LIQ_RATIO", "SRF_AMT");

    private static final String RMP_4W = "RMP_4W";
    private static final int SPARK_POINTS = 60;
    /** Long enough for 60 weekly observations of LIQ_RATIO. */
    private static final int HISTORY_DAYS = 450;

    private static final int RMP_WINDOW_DAYS = 28;

    /**
     * Calendar days a series may lag before its card is flagged: NY Fed reference rates are published the next business day,
     * H.4.1 / H.8 weekly data up to ~10 days after the week, monthly data about five weeks after the month it is dated on.
     */
    private static final Map<Cadence, Integer> MAX_LAG_DAYS =
            Map.of(Cadence.DAILY, 5, Cadence.WEEKLY, 14, Cadence.MONTHLY, 70, Cadence.QUARTERLY, 130);
    /** H.8 bank assets come out on Friday for the week ending nine days earlier, and the ratio waits for them. */
    private static final Map<String, Integer> MAX_LAG_OVERRIDES = Map.of("BANK_ASSETS", 18, "LIQ_RATIO", 18);

    private static final List<String> ROW_1 = List.of("SOFR_IORB", "TGCR_IORB", "SOFR_EFFR", "SOFR99_IORB");
    private static final List<String> ROW_2 = List.of("LIQ_RATIO", "RESERVES", "ONRRP_AMT", "TGA");
    private static final List<String> ROW_3 = List.of("SRF_AMT", RMP_4W, "HY_OAS");

    private final LiquidityCalcService calc;
    private final LiquidityThresholdService thresholds;
    private final LiquidityManualService manual;
    private final LiquiditySyncService sync;
    private final LiquidityObservationRepository obsRepo;
    private final AppConfigService config;
    private final Clock clock;

    public LiquidityDashboardService(
            LiquidityCalcService calc,
            LiquidityThresholdService thresholds,
            LiquidityManualService manual,
            LiquiditySyncService sync,
            LiquidityObservationRepository obsRepo,
            AppConfigService config,
            Clock clock) {
        this.calc = calc;
        this.thresholds = thresholds;
        this.manual = manual;
        this.sync = sync;
        this.obsRepo = obsRepo;
        this.config = config;
        this.clock = clock;
    }

    /** Every raw input of every card comes from one {@code IN} query (L-B2); {@code observationCount} is now 0 or 1 (EXISTS). */
    public Dashboard dashboard() {
        LocalDate today = MarketDates.today(clock);
        LocalDate from = today.minusDays(HISTORY_DAYS);
        boolean fredConfigured = !config.resolveFredApiKey().isBlank();
        Map<String, ThresholdRule> rules = thresholds.effectiveRules();
        List<LiquidityManualSeries> manualSeries = manual.list();
        List<String> manualCodes =
                manualSeries.stream().map(LiquidityManualSeries::getCode).toList();
        List<String> wanted = new ArrayList<>();
        for (List<String> codes : List.of(ROW_1, ROW_2, ROW_3, manualCodes)) {
            codes.forEach(c -> wanted.add(c.equals(RMP_4W) ? "RMP_BILLS" : c));
        }
        LiquidityCalcService.Loads cache = calc.prefetch(wanted, from, today);

        List<Card> cards = new ArrayList<>();
        addCards(cards, ROW_1, 1, from, today, cache, rules, fredConfigured, manualSeries);
        addCards(cards, ROW_2, 2, from, today, cache, rules, fredConfigured, manualSeries);
        addCards(cards, ROW_3, 3, from, today, cache, rules, fredConfigured, manualSeries);
        addCards(cards, manualCodes, 3, from, today, cache, rules, fredConfigured, manualSeries);

        LiquidityStatus overall = LiquidityStatus.NONE;
        LocalDate asOf = null;
        String iorb = calc.iorbWarning(today);
        if (iorb != null) cards.replaceAll(c -> usesIorb(c.code()) ? c.withWarning(iorb) : c);
        for (Card c : cards) {
            if (OVERALL_CODES.contains(c.code())) overall = LiquidityStatus.worse(overall, c.status());
            if (c.latest() != null
                    && !c.code().equals(RMP_4W)
                    && (asOf == null || c.latest().date().isAfter(asOf))) {
                asOf = c.latest().date();
            }
        }
        return new Dashboard(
                asOf,
                overall,
                cards,
                sync.sourceStatuses(),
                fredConfigured,
                sync.isRunning(),
                obsRepo.findFirstBy().isPresent() ? 1 : 0,
                iorb == null ? List.of() : List.of(iorb));
    }

    /** Every stored series with its newest observation, for the settings page (C4). */
    public List<Freshness.Row> freshness() {
        LocalDate today = MarketDates.today(clock);
        Map<String, LocalDate> latest = new HashMap<>();
        for (Object[] row : obsRepo.maxObsDateByCode()) latest.put((String) row[0], (LocalDate) row[1]);
        List<Freshness.Row> out = new ArrayList<>();
        for (LiquiditySeries s : LiquiditySeries.values()) {
            if (s.isDerived()) continue;
            out.add(Freshness.Row.of(
                    s.code(),
                    s.label(),
                    s.source().name(),
                    s.frequency().name(),
                    latest.get(s.code()),
                    today,
                    maxLagDays(s.code(), Cadence.of(s.frequency()))));
        }
        for (LiquidityManualSeries m : manual.list()) {
            out.add(Freshness.Row.of(
                    m.getCode(),
                    m.getName(),
                    LiquiditySource.MANUAL.name(),
                    null,
                    latest.get(m.getCode()),
                    today,
                    null));
        }
        return out;
    }

    private void addCards(
            List<Card> out,
            List<String> codes,
            int row,
            LocalDate from,
            LocalDate today,
            LiquidityCalcService.Loads cache,
            Map<String, ThresholdRule> rules,
            boolean fredConfigured,
            List<LiquidityManualSeries> manualSeries) {
        for (String code : codes) {
            out.add(
                    code.equals(RMP_4W)
                            ? rmpCard(row, from, today, cache)
                            : card(code, row, from, today, cache, rules, fredConfigured, manualSeries));
        }
    }

    private Card card(
            String code,
            int row,
            LocalDate from,
            LocalDate today,
            LiquidityCalcService.Loads cache,
            Map<String, ThresholdRule> rules,
            boolean fredConfigured,
            List<LiquidityManualSeries> manualSeries) {
        List<SeriesPoint> points = calc.series(code, from, today, cache);
        Optional<LiquiditySeries> known = LiquiditySeries.find(code);
        if (known.isPresent()) return buildCard(known.get(), row, points, rules.get(code), fredConfigured, today);
        LiquidityManualSeries m = manualSeries.stream()
                .filter(s -> s.getCode().equals(code))
                .findFirst()
                .orElse(null);
        String name = m == null ? code : m.getName();
        String unit = m == null ? "" : m.getUnit();
        return buildCard(
                code,
                name,
                unit,
                row,
                points,
                rules.get(code),
                false,
                today,
                Cadence.infer(points),
                null,
                List.of(LiquiditySource.MANUAL.name()),
                m == null ? null : m.getDescription(),
                null);
    }

    /** One built-in indicator card from its points (oldest first); shared with the QE radar so both pages draw cards the same way. */
    public static Card buildCard(
            LiquiditySeries series,
            int row,
            List<SeriesPoint> points,
            ThresholdRule rule,
            boolean fredConfigured,
            LocalDate today) {
        Cadence cadence = Cadence.of(series.frequency());
        return buildCard(
                series.code(),
                series.label(),
                series.unit(),
                row,
                points,
                rule,
                fredConfigured,
                today,
                cadence,
                series.frequency().name(),
                sourcesOf(series),
                series.description(),
                maxLagDays(series.code(), cadence));
    }

    private static Card buildCard(
            String code,
            String name,
            String unit,
            int row,
            List<SeriesPoint> points,
            ThresholdRule rule,
            boolean fredConfigured,
            LocalDate today,
            Cadence cadence,
            String frequency,
            List<String> sources,
            String description,
            Integer maxLagDays) {
        SeriesPoint latest = points.isEmpty() ? null : points.get(points.size() - 1);
        ChangeBasis basis = basisFor(cadence);
        SeriesPoint prev = basis.previous(points, latest, cadence);
        ThresholdRule effective = rule != null && rule.enabled() ? rule : null;
        LiquidityStatus status =
                effective == null || latest == null ? LiquidityStatus.NONE : effective.evaluate(latest.value());
        LiquidityStatus prevStatus =
                effective == null || prev == null ? LiquidityStatus.NONE : effective.evaluate(prev.value());
        boolean needsFred = latest == null
                && !fredConfigured
                && LiquiditySeries.find(code).map(LiquiditySeries::needsFred).orElse(false);
        List<SeriesPoint> spark = points.subList(Math.max(0, points.size() - SPARK_POINTS), points.size());
        Freshness freshness = latest == null ? null : Freshness.of(latest.date(), today, maxLagDays);
        return new Card(
                code,
                name,
                unit,
                row,
                latest,
                prev,
                change(latest, prev),
                prev == null ? null : basis,
                status,
                prevStatus,
                effective,
                spark,
                needsFred,
                freshness,
                frequency,
                sources,
                description,
                null);
    }

    /** Daily and weekly series compare with a week earlier, monthly ones with the previous month. */
    static ChangeBasis basisFor(Cadence cadence) {
        if (cadence == Cadence.MONTHLY) return ChangeBasis.MONTH;
        if (cadence == Cadence.QUARTERLY) return ChangeBasis.QUARTER;
        return ChangeBasis.WEEK;
    }

    static Integer maxLagDays(String code, Cadence cadence) {
        Integer override = MAX_LAG_OVERRIDES.get(code);
        return override != null ? override : cadence == null ? null : MAX_LAG_DAYS.get(cadence);
    }

    /** The source of a raw series, or the distinct sources of a derived series' inputs. */
    static List<String> sourcesOf(LiquiditySeries series) {
        if (!series.isDerived()) return List.of(series.source().name());
        Set<String> out = new LinkedHashSet<>();
        for (String dep : series.dependencies()) {
            LiquiditySeries.find(dep).ifPresent(d -> out.addAll(sourcesOf(d)));
        }
        return List.copyOf(out);
    }

    /** Bills bought by the Fed over the last 4 weeks (RMP): a rolling sum, sampled weekly for the sparkline. */
    private Card rmpCard(int row, LocalDate from, LocalDate today, LiquidityCalcService.Loads cache) {
        List<SeriesPoint> raw = calc.series("RMP_BILLS", from, today, cache);
        SeriesPoint latest = new SeriesPoint(today, rollingSum(raw, today));
        SeriesPoint prev = new SeriesPoint(today.minusDays(7), rollingSum(raw, today.minusDays(7)));
        List<SeriesPoint> spark = new ArrayList<>();
        for (int weeks = 25; weeks >= 0; weeks--) {
            LocalDate d = today.minusDays(7L * weeks);
            spark.add(new SeriesPoint(d, rollingSum(raw, d)));
        }
        return new Card(
                RMP_4W,
                "短债购买（近 4 周合计）",
                "bn",
                row,
                latest,
                prev,
                change(latest, prev),
                ChangeBasis.WEEK,
                LiquidityStatus.NONE,
                LiquidityStatus.NONE,
                null,
                spark,
                false,
                null,
                LiquiditySeries.Frequency.EVENT.name(),
                List.of(LiquiditySource.NYFED.name()),
                "近 28 天美联储购买短期国债（含储备管理购买 RMP）的合计",
                null);
    }

    private static double rollingSum(List<SeriesPoint> points, LocalDate end) {
        double sum = LiquidityCalcService.window(points, end.minusDays(RMP_WINDOW_DAYS - 1L), end).stream()
                .mapToDouble(SeriesPoint::value)
                .sum();
        return LiquidityCalcService.round(sum);
    }

    private static Double change(SeriesPoint latest, SeriesPoint prev) {
        return latest == null || prev == null ? null : LiquidityCalcService.round(latest.value() - prev.value());
    }
}
