package com.stockcard.service.marketvaluation;

import com.stockcard.entity.MvFactsetReport;
import com.stockcard.entity.MvManualSeries;
import com.stockcard.repository.MvFactsetReportRepository;
import com.stockcard.repository.MvObservationRepository;
import com.stockcard.service.AppConfigService;
import com.stockcard.service.common.ChangeBasis;
import com.stockcard.service.common.ChangeBasis.Cadence;
import com.stockcard.service.common.Freshness;
import com.stockcard.service.common.MarketDates;
import com.stockcard.service.common.SeriesPoint;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;

/** Everything the overview page needs in one response (design §5.6). */
@Service
public class MvDashboardService {

    public record PrevPoint(LocalDate date, double value) {}

    /**
     * {@code prev} is the point {@code change} is measured against and {@code changeBasis} says how far back it is (C10);
     * {@code frequency}, {@code sources} and {@code description} feed the ⓘ popover (C9). {@code anchorDate}: for daily estimates
     * extrapolated from sparse fundamentals, the date of the newest fundamentals anchor the value rests on (V-D7).
     */
    public record Card(
            String code,
            String name,
            String unit,
            String group,
            String direction,
            Double value,
            LocalDate date,
            PrevPoint prev,
            Double change,
            ChangeBasis changeBasis,
            Double percentile,
            List<Object[]> spark,
            boolean stale,
            Freshness freshness,
            boolean estimate,
            String missing,
            String frequency,
            List<String> sources,
            String description,
            LocalDate anchorDate) {

        public Card(
                String code,
                String name,
                String unit,
                String group,
                String direction,
                Double value,
                LocalDate date,
                PrevPoint prev,
                Double change,
                ChangeBasis changeBasis,
                Double percentile,
                List<Object[]> spark,
                boolean stale,
                Freshness freshness,
                boolean estimate,
                String missing,
                String frequency,
                List<String> sources,
                String description) {
            this(
                    code,
                    name,
                    unit,
                    group,
                    direction,
                    value,
                    date,
                    prev,
                    change,
                    changeBasis,
                    percentile,
                    spark,
                    stale,
                    freshness,
                    estimate,
                    missing,
                    frequency,
                    sources,
                    description,
                    null);
        }
    }

    public record ProfItem(
            String code,
            String name,
            String unit,
            Double value,
            LocalDate date,
            String quarter,
            PrevPoint prev,
            Double change,
            ChangeBasis changeBasis,
            boolean stale,
            Freshness freshness,
            String missing,
            String frequency,
            List<String> sources,
            String description) {}

    public record Quadrant(String valuation, String earnings, String text) {}

    /**
     * The thermometer one month earlier (same window, today's data), for "较 1 个月前" on the overview; {@code percentiles} maps
     * each usable component's key to its percentile then, so the UI can say which one moved the reading.
     */
    public record TemperatureRef(
            LocalDate date, Double value, String level, boolean conclusive, Map<String, Double> percentiles) {

        static TemperatureRef of(LocalDate date, MvStatsService.Temperature t) {
            Map<String, Double> percentiles = new LinkedHashMap<>();
            for (MvStatsService.Component c : t.components()) {
                if (!c.excluded() && c.percentile() != null) percentiles.put(c.key(), c.percentile());
            }
            return new TemperatureRef(date, t.value(), t.level(), t.conclusive(), percentiles);
        }
    }

    /** A rule-based takeaway next to the quadrant verdict (V-U8); {@code tone} is WARN, GOOD or INFO. */
    public record Signal(String tone, String text) {}

    /** {@code pinned}: manual series the user pinned to the overview (V-U5), group MANUAL. */
    public record Dashboard(
            LocalDate asOf,
            String window,
            MvStatsService.Temperature temperature,
            TemperatureRef temperaturePrev,
            List<Card> cards,
            Map<String, ProfItem> profitability,
            Quadrant quadrant,
            List<Signal> signals,
            List<MvSyncService.SourceStatus> sources,
            boolean fredConfigured,
            boolean syncRunning,
            boolean hasData,
            List<Card> pinned) {}

    private record CardDef(String code, String group) {}

    private static final List<CardDef> CARDS = List.of(
            new CardDef("SPX_CAPE_D", "ABSOLUTE"),
            new CardDef("BUFFETT_D", "ABSOLUTE"),
            new CardDef("SPX_PE_D", "ABSOLUTE"),
            new CardDef("FS_FWD_PE", "ABSOLUTE"),
            new CardDef("SPX_PS_D", "ABSOLUTE"),
            new CardDef("SPX_DY_D", "ABSOLUTE"),
            new CardDef("ERP_REAL_D", "RELATIVE"),
            new CardDef("ERP_NOM_D", "RELATIVE"),
            new CardDef("ERP_FWD", "RELATIVE"),
            new CardDef("TIPS10Y", "RELATIVE"),
            new CardDef("RSP_SPY", "STRUCTURE"),
            new CardDef("VIX", "STRUCTURE"));

    private static final Map<String, String> PROFITABILITY = new LinkedHashMap<>();

    static {
        PROFITABILITY.put("epsYoy", "SPX_EPS_YOY");
        PROFITABILITY.put("netMargin", "SPX_NET_MARGIN");
        PROFITABILITY.put("roe", "SPX_ROE");
        PROFITABILITY.put("profitGdp", "PROFIT_GDP");
        PROFITABILITY.put("fsEpsGrowthQ", "FS_EPS_G_Q");
        PROFITABILITY.put("fsFwdEpsChg13w", "FS_FWD_EPS_CHG_13W");
        PROFITABILITY.put("fsEpsGrowthNextYear", "FS_EPS_G_NY");
    }

    private static final int CARD_HISTORY_DAYS = 400;
    /** Quarterly fundamentals (PS, PB) lag by more than a year. */
    private static final int ANCHOR_LOOKBACK_DAYS = 800;

    private static final int PROFITABILITY_HISTORY_DAYS = 1200;
    /** Manual series are often quarterly or sparser. */
    private static final int MANUAL_HISTORY_DAYS = 800;

    private static final int SPARK_DAYS = 365;
    private static final int SPARK_POINTS = 60;
    private static final double STALE_FACTOR = 1.5;

    /** Revisions smaller than this are "flat" (FactSet rounds the forward PE, see FS_FWD_EPS_CHG_4W). */
    static final double REVISION_FLAT_PCT = 0.6;
    /** RSP/SPY moving this much in three months means breadth is clearly widening / narrowing. */
    static final double BREADTH_CHANGE_PCT = 3;

    static final double VIX_FEAR = 30;
    static final double VIX_CALM = 14;
    /** A revision older than this is not "current" any more. */
    private static final int REVISION_MAX_AGE_DAYS = 21;

    /** Valuation level -> [strong, moderate, declining earnings] wording (design §5.6: 6 levels x 3). */
    private static final Map<String, String[]> QUADRANT_TEXT = Map.of(
            "极便宜", new String[] {"估值极低且盈利强劲，具备较大安全边际", "估值极低，盈利温和，安全边际较高", "估值极低，但盈利下滑，需警惕价值陷阱"},
            "偏便宜", new String[] {"估值偏低且盈利高增长，性价比较高", "估值偏低，盈利温和增长", "估值偏低，但盈利下滑，等待盈利企稳"},
            "中性", new String[] {"估值中性，盈利强劲，基本面提供支撑", "估值与盈利大体匹配，没有明显偏离", "估值中性，但盈利下滑，留意估值下修压力"},
            "偏贵", new String[] {"估值偏贵，但盈利强劲可以部分消化", "估值偏贵，盈利增长温和，容错空间有限", "估值偏贵且盈利下滑，风险收益比下降"},
            "昂贵", new String[] {"估值昂贵，但盈利高增长提供一定支撑", "估值昂贵，盈利增长温和，对回调较敏感", "估值昂贵且盈利下滑，需高度警惕"},
            "历史极端", new String[] {"估值处于历史极端，即使盈利强劲也需谨慎", "估值处于历史极端，盈利不足以支撑，回撤风险高", "估值处于历史极端且盈利下滑，风险极高"});

    private final MvCalcService calc;
    private final MvStatsService stats;
    private final MvSyncService syncService;
    private final MvManualService manualService;
    private final MvObservationRepository obsRepo;
    private final MvFactsetReportRepository factsetRepo;
    private final AppConfigService config;
    private final Clock clock;

    @Autowired
    public MvDashboardService(
            MvCalcService calc,
            MvStatsService stats,
            MvSyncService syncService,
            MvManualService manualService,
            MvObservationRepository obsRepo,
            MvFactsetReportRepository factsetRepo,
            AppConfigService config,
            Clock clock) {
        this.calc = calc;
        this.stats = stats;
        this.syncService = syncService;
        this.manualService = manualService;
        this.obsRepo = obsRepo;
        this.factsetRepo = factsetRepo;
        this.config = config;
        this.clock = clock;
    }

    // ---- cache (V-B2) ----

    /** Everything that depends only on the stored data, the window, the US date and whether FRED is configured. */
    private record Computed(
            LocalDate asOf,
            MvStatsService.Temperature temperature,
            TemperatureRef temperaturePrev,
            List<Card> cards,
            Map<String, ProfItem> profitability,
            Quadrant quadrant,
            List<Signal> signals,
            List<Card> pinned) {}

    private record CacheKey(String window, LocalDate day, boolean fred) {}

    private final Map<CacheKey, Computed> cache = new ConcurrentHashMap<>();
    private final Map<CacheKey, MvStatsService.Temperature> commonSampleCache = new ConcurrentHashMap<>();

    @EventListener
    public void onSyncFinished(MvSyncFinishedEvent event) {
        cache.clear();
        commonSampleCache.clear();
    }

    /** After the commit, so a request racing the edit cannot put the old data back into the cache. */
    @TransactionalEventListener(fallbackExecution = true)
    public void onManualDataChanged(MvManualDataChangedEvent event) {
        cache.clear();
        commonSampleCache.clear();
    }

    /**
     * The thermometer alone; {@code commonSample} ranks every component over the period all of them cover (V-D1). The default
     * mode is the dashboard's own (cached) reading.
     */
    public MvStatsService.Temperature temperature(String windowText, boolean commonSample) {
        if (!commonSample) return dashboard(windowText).temperature();
        MvStatsService.Window window = MvStatsService.Window.parse(windowText);
        LocalDate today = MarketDates.today(clock);
        boolean fred = !config.resolveFredApiKey().isBlank();
        CacheKey key = new CacheKey(window.wire(), today, fred);
        MvStatsService.Temperature t = commonSampleCache.get(key);
        if (t == null) {
            t = stats.temperature(calc.session(), window, today, fred, true);
            commonSampleCache.keySet().removeIf(old -> !old.day().equals(today));
            commonSampleCache.put(key, t);
        }
        return t;
    }

    /**
     * The derived series, percentiles and both thermometers are cached per window until a sync finishes, a manual series changes or
     * the US date rolls over; the sync state and source health are read fresh on every request.
     */
    public Dashboard dashboard(String windowText) {
        MvStatsService.Window window = MvStatsService.Window.parse(windowText);
        LocalDate today = MarketDates.today(clock);
        boolean fred = !config.resolveFredApiKey().isBlank();
        CacheKey key = new CacheKey(window.wire(), today, fred);
        Computed c = cache.get(key);
        if (c == null) {
            c = compute(window, today, fred);
            cache.keySet().removeIf(k -> !k.day().equals(today));
            cache.put(key, c);
        }
        return new Dashboard(
                c.asOf(),
                window.wire(),
                c.temperature(),
                c.temperaturePrev(),
                c.cards(),
                c.profitability(),
                c.quadrant(),
                c.signals(),
                syncService.sourceStatuses(),
                fred,
                syncService.isRunning(),
                syncService.hasData(),
                c.pinned());
    }

    private Computed compute(MvStatsService.Window window, LocalDate today, boolean fred) {
        MvCalcService.Session session = calc.session();

        MvStatsService.Temperature temperature = stats.temperature(session, window, today, fred);
        LocalDate monthAgo = today.minusMonths(1);
        TemperatureRef prev = TemperatureRef.of(monthAgo, stats.temperature(session, window, monthAgo, fred));

        List<Card> cards = new ArrayList<>();
        for (CardDef def : CARDS) cards.add(card(session, def, today, window, fred));
        Map<String, ProfItem> profitability = new LinkedHashMap<>();
        PROFITABILITY.forEach((key, code) -> profitability.put(key, profItem(session, code, today, fred)));

        SeriesPoint spx = MvCalcService.last(session.get("PX_SPX", today.minusDays(CARD_HISTORY_DAYS)));
        LocalDate asOf = spx != null
                ? spx.date()
                : cards.stream()
                        .map(Card::date)
                        .filter(d -> d != null)
                        .max(LocalDate::compareTo)
                        .orElse(null);
        SeriesPoint revision4w = MvCalcService.asOf(
                session.get("FS_FWD_EPS_CHG_4W", today.minusDays(CARD_HISTORY_DAYS)), today, REVISION_MAX_AGE_DAYS);
        List<Signal> signals = signals(
                cards, profitability, revision4w == null ? null : revision4w.value(), rspSpyChange3m(session, today));
        return new Computed(
                asOf,
                temperature,
                prev,
                List.copyOf(cards),
                java.util.Collections.unmodifiableMap(profitability),
                quadrant(temperature, profitability),
                List.copyOf(signals),
                pinnedCards(session, today));
    }

    /** Manual series pinned to the overview (V-U5): latest value, change against the previous observation's cadence, sparkline. */
    private List<Card> pinnedCards(MvCalcService.Session session, LocalDate today) {
        if (manualService == null) return List.of();
        List<Card> out = new ArrayList<>();
        for (MvManualSeries m : manualService.list()) {
            if (m.isPinned())
                out.add(manualCard(m, session.get(m.getCode(), today.minusDays(MANUAL_HISTORY_DAYS)), today));
        }
        return List.copyOf(out);
    }

    static Card manualCard(MvManualSeries m, List<SeriesPoint> series, LocalDate today) {
        List<String> sources = List.of(MvSource.MANUAL.name());
        SeriesPoint last = MvCalcService.last(series);
        if (last == null) {
            return new Card(
                    m.getCode(),
                    m.getName(),
                    m.getUnit(),
                    "MANUAL",
                    MvSeries.Direction.NONE.name(),
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    List.of(),
                    false,
                    null,
                    false,
                    "NO_DATA",
                    MvSeries.Frequency.EVENT.name(),
                    sources,
                    m.getDescription());
        }
        Cadence cadence = Cadence.infer(series);
        ChangeBasis basis = cadence == Cadence.QUARTERLY
                ? ChangeBasis.QUARTER
                : cadence == Cadence.WEEKLY || cadence == Cadence.DAILY ? ChangeBasis.WEEK : ChangeBasis.MONTH;
        SeriesPoint prev = basis.previous(series, last, cadence);
        return new Card(
                m.getCode(),
                m.getName(),
                m.getUnit(),
                "MANUAL",
                MvSeries.Direction.NONE.name(),
                last.value(),
                last.date(),
                prev == null ? null : new PrevPoint(prev.date(), prev.value()),
                prev == null ? null : last.value() - prev.value(),
                prev == null ? null : basis,
                null,
                spark(series, last.date()),
                false,
                Freshness.of(last.date(), today, null),
                false,
                null,
                MvSeries.Frequency.EVENT.name(),
                sources,
                m.getDescription());
    }

    /** Every stored series with its newest observation, for the settings page (C4). */
    public List<Freshness.Row> freshness() {
        LocalDate today = MarketDates.today(clock);
        Map<String, LocalDate> latest = new HashMap<>();
        for (Object[] row : obsRepo.maxObsDateByCode()) latest.put((String) row[0], (LocalDate) row[1]);
        List<Freshness.Row> out = new ArrayList<>();
        for (MvCatalog.Info info : MvCatalog.all()) {
            if (info.kind() != MvSeries.Kind.RAW || info.source() == null) continue;
            out.add(Freshness.Row.of(
                    info.code(),
                    info.name(),
                    info.source().name(),
                    info.frequency().name(),
                    latest.get(info.code()),
                    today,
                    maxLagDays(info)));
        }
        for (MvManualSeries m : manualService.list()) {
            out.add(Freshness.Row.of(
                    m.getCode(), m.getName(), MvSource.MANUAL.name(), null, latest.get(m.getCode()), today, null));
        }
        return out;
    }

    private Card card(
            MvCalcService.Session session, CardDef def, LocalDate today, MvStatsService.Window window, boolean fred) {
        MvCatalog.Info info = MvCatalog.find(def.code()).orElseThrow();
        List<SeriesPoint> series = session.get(def.code(), today.minusDays(CARD_HISTORY_DAYS));
        SeriesPoint last = MvCalcService.last(series);
        String frequency = info.frequency().name();
        List<String> sources = sourcesOf(info.code());
        if (last == null) {
            return new Card(
                    def.code(),
                    info.name(),
                    info.unit(),
                    def.group(),
                    info.direction().name(),
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    List.of(),
                    false,
                    null,
                    info.estimate(),
                    missingReason(info, fred),
                    frequency,
                    sources,
                    info.description());
        }
        ChangeBasis basis = basisFor(info.frequency());
        SeriesPoint prev = basis.previous(series, last, Cadence.of(info.frequency()));
        Double percentile = null;
        if (info.direction() != MvSeries.Direction.NONE) {
            MvStatsService.Percentile p = stats.percentileOf(session, def.code(), last.value(), last.date(), window);
            if (p.enough() && p.percentile() != null) {
                percentile = info.direction() == MvSeries.Direction.LOWER_IS_EXPENSIVE
                        ? 100 - p.percentile()
                        : p.percentile();
            }
        }
        Freshness freshness = Freshness.of(last.date(), today, maxLagDays(info));
        return new Card(
                def.code(),
                info.name(),
                info.unit(),
                def.group(),
                info.direction().name(),
                last.value(),
                last.date(),
                prev == null ? null : new PrevPoint(prev.date(), prev.value()),
                prev == null ? null : last.value() - prev.value(),
                prev == null ? null : basis,
                percentile,
                spark(series, last.date()),
                freshness.stale(),
                freshness,
                info.estimate(),
                null,
                frequency,
                sources,
                info.description(),
                anchorDate(session, def.code(), last.date()));
    }

    /** The fundamentals a daily estimate is extrapolated from (the ERP estimates through their earnings yield). */
    private static final Map<String, List<String>> ANCHORS = Map.of(
            "SPX_CAPE_D", List.of("SPX_CAPE", "SPX_CAPE_SPOT"),
            "SPX_PE_D", List.of("SPX_PE", "SPX_PE_SPOT"),
            "SPX_PS_D", List.of("SPX_PS", "SPX_PS_SPOT"),
            "SPX_PB_D", List.of("SPX_PB", "SPX_PB_SPOT"),
            "SPX_DY_D", List.of("SPX_DY", "SPX_DY_SPOT"),
            "BUFFETT_D", List.of("US_EQ_MV"),
            "ERP_REAL_D", List.of("SPX_CAPE", "SPX_CAPE_SPOT"),
            "ERP_NOM_D", List.of("SPX_PE", "SPX_PE_SPOT"));

    /** The newest anchor observation on or before {@code date}; null for series that are not extrapolated. */
    static LocalDate anchorDate(MvCalcService.Session session, String code, LocalDate date) {
        List<String> anchors = ANCHORS.get(code);
        if (anchors == null) return null;
        LocalDate best = null;
        for (String a : anchors) {
            SeriesPoint p = MvCalcService.asOf(session.get(a, date.minusDays(ANCHOR_LOOKBACK_DAYS)), date);
            if (p != null && (best == null || p.date().isAfter(best))) best = p.date();
        }
        return best;
    }

    private ProfItem profItem(MvCalcService.Session session, String code, LocalDate today, boolean fred) {
        MvCatalog.Info info = MvCatalog.find(code).orElseThrow();
        List<SeriesPoint> series = session.get(code, today.minusDays(PROFITABILITY_HISTORY_DAYS));
        SeriesPoint last = MvCalcService.last(series);
        String frequency = info.frequency().name();
        List<String> sources = sourcesOf(code);
        if (last == null) {
            return new ProfItem(
                    code,
                    info.name(),
                    info.unit(),
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    false,
                    null,
                    missingReason(info, fred),
                    frequency,
                    sources,
                    info.description());
        }
        ChangeBasis basis = basisFor(info.frequency());
        SeriesPoint prev = basis.previous(series, last, Cadence.of(info.frequency()));
        Freshness freshness = Freshness.of(last.date(), today, maxLagDays(info));
        return new ProfItem(
                code,
                info.name(),
                info.unit(),
                last.value(),
                last.date(),
                fiscalQuarter(code, last.date()),
                prev == null ? null : new PrevPoint(prev.date(), prev.value()),
                prev == null ? null : last.value() - prev.value(),
                prev == null ? null : basis,
                freshness.stale(),
                freshness,
                null,
                frequency,
                sources,
                info.description());
    }

    /** Valuations move daily and weekly but are read month over month; quarterly fundamentals compare with the previous quarter. */
    static ChangeBasis basisFor(MvSeries.Frequency frequency) {
        return frequency == MvSeries.Frequency.QUARTERLY ? ChangeBasis.QUARTER : ChangeBasis.MONTH;
    }

    private static int maxLagDays(MvCatalog.Info info) {
        return (int) Math.ceil(info.typicalLagDays() * STALE_FACTOR);
    }

    /** Raw sources a series is read from, including the backup source that fills it when the primary one is down. */
    static List<String> sourcesOf(String code) {
        Set<String> out = new LinkedHashSet<>();
        collectSources(code, out);
        return List.copyOf(out);
    }

    private static void collectSources(String code, Set<String> out) {
        MvCatalog.Info info = MvCatalog.find(code).orElse(null);
        if (info == null) return;
        if (info.source() != null) out.add(info.source().name());
        String fallback = MvCalcService.FALLBACKS.get(code);
        if (fallback != null) collectSources(fallback, out);
        for (String dep : info.dependencies()) collectSources(dep, out);
    }

    /** FS_EPS_G_Q is a statement about one fiscal quarter, which only the weekly bookkeeping knows. */
    private String fiscalQuarter(String code, LocalDate date) {
        if (!"FS_EPS_G_Q".equals(code)) return null;
        return factsetRepo.findByWeekFridayGreaterThanEqual(date.minusDays(7)).stream()
                .filter(r -> date.equals(r.getReportDate()))
                .map(MvFactsetReport::getFiscalQuarter)
                .filter(q -> q != null)
                .findFirst()
                .orElse(null);
    }

    private static String missingReason(MvCatalog.Info info, boolean fredConfigured) {
        return info.needsFred() && !fredConfigured ? "NO_FRED_KEY" : "NO_DATA";
    }

    /** The last year of observations, one per week (the week's last), at most 60 points. */
    static List<Object[]> spark(List<SeriesPoint> series, LocalDate end) {
        TreeMap<LocalDate, SeriesPoint> byWeek = new TreeMap<>();
        for (SeriesPoint p : series) {
            if (p.date().isBefore(end.minusDays(SPARK_DAYS))) continue;
            byWeek.put(p.date().minusDays(p.date().getDayOfWeek().getValue() - 1L), p);
        }
        List<Object[]> out = new ArrayList<>();
        byWeek.values().forEach(p -> out.add(new Object[] {p.date().toString(), p.value()}));
        return out.size() > SPARK_POINTS ? new ArrayList<>(out.subList(out.size() - SPARK_POINTS, out.size())) : out;
    }

    /** Earnings strength comes from FactSet's next-year growth when available, otherwise from the trailing EPS growth. */
    static Quadrant quadrant(MvStatsService.Temperature temperature, Map<String, ProfItem> profitability) {
        if (temperature.level() == null) return null;
        Double growth = Optional.ofNullable(profitability.get("fsEpsGrowthNextYear"))
                .map(ProfItem::value)
                .orElseGet(() -> Optional.ofNullable(profitability.get("epsYoy"))
                        .map(ProfItem::value)
                        .orElse(null));
        if (growth == null) return new Quadrant(temperature.level(), null, "估值" + temperature.level() + "，盈利数据暂缺");
        int idx = growth >= 10 ? 0 : growth >= 0 ? 1 : 2;
        String earnings = idx == 0 ? "强" : idx == 1 ? "温和" : "下滑";
        return new Quadrant(temperature.level(), earnings, QUADRANT_TEXT.get(temperature.level())[idx]);
    }

    /** RSP/SPY now against three months earlier, in percent; null without both points. */
    private static Double rspSpyChange3m(MvCalcService.Session session, LocalDate today) {
        List<SeriesPoint> series = session.get("RSP_SPY", today.minusDays(CARD_HISTORY_DAYS));
        SeriesPoint last = MvCalcService.last(series);
        if (last == null) return null;
        SeriesPoint before = MvCalcService.asOf(series, last.date().minusMonths(3), 10);
        return before == null || before.value() == 0 ? null : (last.value() / before.value() - 1) * 100;
    }

    /**
     * Rule-based takeaways that the six-by-three quadrant text cannot express (V-U8): earnings revisions turning negative, a
     * negative risk premium, narrowing breadth, and extreme volatility. Warnings come first.
     */
    static List<Signal> signals(
            List<Card> cards, Map<String, ProfItem> profitability, Double revision4w, Double rspSpy3m) {
        List<Signal> out = new ArrayList<>();
        Double revision13w = Optional.ofNullable(profitability.get("fsFwdEpsChg13w"))
                .map(ProfItem::value)
                .orElse(null);
        if (revision4w != null && revision4w <= -REVISION_FLAT_PCT) {
            out.add(new Signal("WARN", "盈利修正转负：远期 EPS 近 4 周下修 " + pct(-revision4w)));
        } else if (revision13w != null && revision13w < 0) {
            out.add(new Signal("WARN", "远期 EPS 近 13 周累计下修 " + pct(-revision13w) + "，盈利预期在走弱"));
        } else if (revision4w != null && revision4w >= REVISION_FLAT_PCT) {
            out.add(new Signal("GOOD", "盈利预期上修：远期 EPS 近 4 周 +" + pct(revision4w)));
        }

        List<String> negativeErp = new ArrayList<>();
        for (Card c : cards) {
            if (c.code().startsWith("ERP_") && c.value() != null && c.value() < 0)
                negativeErp.add(c.name() + " " + signedPct(c.value()));
        }
        if (!negativeErp.isEmpty()) {
            out.add(new Signal("WARN", "ERP < 0：" + String.join("、", negativeErp) + "，股票相对债券几乎没有风险补偿"));
        }

        Double epsYoy = Optional.ofNullable(profitability.get("epsYoy"))
                .map(ProfItem::value)
                .orElse(null);
        if (epsYoy != null && epsYoy < 0) out.add(new Signal("WARN", "TTM EPS 同比 " + signedPct(epsYoy) + "，盈利处于下行期"));

        if (rspSpy3m != null && rspSpy3m <= -BREADTH_CHANGE_PCT) {
            out.add(new Signal("WARN", "RSP/SPY 近 3 个月 " + signedPct(rspSpy3m) + "：上涨集中在少数大盘股，市场广度走弱"));
        } else if (rspSpy3m != null && rspSpy3m >= BREADTH_CHANGE_PCT) {
            out.add(new Signal("GOOD", "RSP/SPY 近 3 个月 " + signedPct(rspSpy3m) + "：等权指数跑赢，市场广度改善"));
        }

        cards.stream()
                .filter(c -> "VIX".equals(c.code()) && c.value() != null)
                .findFirst()
                .ifPresent(vix -> {
                    if (vix.value() >= VIX_FEAR) out.add(new Signal("WARN", "VIX " + num(vix.value()) + "：市场处于恐慌状态"));
                    else if (vix.value() <= VIX_CALM)
                        out.add(new Signal("INFO", "VIX " + num(vix.value()) + "：波动率很低，情绪偏乐观"));
                });

        out.sort(Comparator.comparingInt(s -> "WARN".equals(s.tone()) ? 0 : 1));
        return out;
    }

    private static String num(double v) {
        return String.format(Locale.ROOT, "%.1f", v);
    }

    private static String pct(double v) {
        return String.format(Locale.ROOT, "%.1f%%", v);
    }

    private static String signedPct(double v) {
        return (v < 0 ? "−" : "+") + pct(Math.abs(v));
    }
}
