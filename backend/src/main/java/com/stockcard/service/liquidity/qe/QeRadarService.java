package com.stockcard.service.liquidity.qe;

import com.stockcard.repository.FedTextEventRepository;
import com.stockcard.repository.QeRadarAlertRepository;
import com.stockcard.service.AppConfigService;
import com.stockcard.service.common.Freshness;
import com.stockcard.service.common.MarketDates;
import com.stockcard.service.common.SeriesPoint;
import com.stockcard.service.liquidity.LiquidityCalcService;
import com.stockcard.service.liquidity.LiquidityDashboardService;
import com.stockcard.service.liquidity.LiquidityDashboardService.Card;
import com.stockcard.service.liquidity.LiquiditySeries;
import com.stockcard.service.liquidity.LiquiditySource;
import com.stockcard.service.liquidity.LiquidityStatus;
import com.stockcard.service.liquidity.LiquiditySyncFinishedEvent;
import com.stockcard.service.liquidity.LiquidityThresholdService;
import com.stockcard.service.liquidity.ThresholdRule;
import com.stockcard.service.liquidity.qe.QeStageEngine.StageResult;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * The QE radar (qe-radar ?5.4): the current stage and likelihood with their indicator cards, cached per day (L-B1). Loading, the
 * assessment maths, the replays and the text queries live in {@link QeRadarData}, {@link QeAssessmentService},
 * {@link QeReplayService} and {@link FedTextQueryService} (L-B6); this class is the API the controller, alerts and weekly report use.
 */
@Service
public class QeRadarService {

    static final LocalDate HISTORY_START = LocalDate.of(2007, 1, 1);
    /** Before this the "ample reserves" regime did not exist, so LIQ_RATIO is not comparable. */
    static final LocalDate LIQ_RATIO_FROM = LocalDate.of(2018, 4, 1);

    private static final int CARD_HISTORY_DAYS = 450;
    private static final int LATEST_TEXTS = 5;

    static final List<String> PRESSURE =
            List.of("STLFSI4", "NFCI", "VIX", "HY_OAS", "SAHM", "SOFR_IORB", "SOFR99_IORB", "LIQ_RATIO");
    static final List<String> INTENT = List.of("CUT_PRICING", "FFTR_HIGH", "RATE_CHANGE_6M");
    static final List<String> ACTION = List.of(
            "SOMA_13W",
            "SOMA_LONG_13W",
            "QE_OPS_28D",
            "PRIMARY_CREDIT_4W",
            "CB_SWAPS_4W",
            "NONSEC_4W",
            "SRF_AMT",
            "NET_LIQ_13W");

    // ---- output records (serialised as the REST payloads) ----

    public record Announced(int level, LocalDate docDate, String title) {}

    public record StageView(int level, String name, List<String> triggers, LocalDate since, Announced announced) {}

    /** {@code groups}: the state of each likelihood group (L-D3), so the UI can show what was counted. */
    public record LikelihoodView(String level, List<String> reasons, List<QeLikelihood.GroupState> groups) {}

    public record Layers(List<Card> pressure, List<Card> intent, List<Card> action) {}

    public record TextSummary(
            Long id,
            LocalDate docDate,
            String title,
            String url,
            String docType,
            List<String> categories,
            double stance,
            boolean hasDirectiveChanges) {}

    public record RadarView(
            LocalDate asOf,
            StageView stage,
            LikelihoodView likelihood,
            List<String> nextSteps,
            Layers layers,
            List<TextSummary> latestTexts,
            long unreadAlerts,
            boolean fredConfigured) {}

    public record Segment(LocalDate from, LocalDate to, int level, List<String> triggers) {}

    public record TextDetail(
            Long id,
            LocalDate docDate,
            String title,
            String url,
            String docType,
            List<String> categories,
            double stance,
            String body,
            JsonNode hits,
            String directive,
            JsonNode directiveChanges) {}

    public record StageBand(LocalDate from, LocalDate to, int level) {}

    public record Lead(
            String code,
            String name,
            LocalDate firstYellow,
            LocalDate firstRed,
            Long leadDaysYellow,
            Long leadDaysRed) {}

    public record ReplayText(Long id, LocalDate docDate, String title, List<String> categories) {}

    public record Replay(
            QeEpisodes.Episode episode,
            LocalDate from,
            LocalDate to,
            List<StageBand> stages,
            Map<String, List<Object[]>> series,
            List<Lead> leads,
            List<ReplayText> texts,
            QeBacktest.EpisodeResult backtest) {}

    /** A fixed engine parameter shown read-only in the settings (L-D8); changing one needs a code change. */
    public record EngineParam(String key, String label, double value, String unit, String description) {}

    /** The parameters plus the likelihood grouping, for the settings page. */
    public record EngineParams(
            List<EngineParam> params, Map<String, List<String>> likelihoodGroups, List<String> likelihoodRule) {}

    /** The stage and likelihood on one date; used by the radar, the alerts and the weekly report. */
    public record Assessment(
            LocalDate asOf,
            StageResult stage,
            Announced announced,
            QeLikelihood.Result likelihood,
            List<String> nextSteps,
            List<QeLikelihood.Signal> signals,
            TextSignal text) {}

    /**
     * The Fed-text indicator: red = a purchase programme was announced, yellow = any other easing language, in the last 60 days.
     * {@code sentence} quotes the sentence that decided the colour (L-D6), null when there is none.
     */
    public record TextSignal(
            LiquidityStatus status, FedTextEventRepository.Summary doc, List<String> categories, String sentence) {}

    private final LiquidityThresholdService thresholds;
    private final QeRadarAlertRepository alertRepo;
    private final QeRadarData data;
    private final QeAssessmentService assessment;
    private final QeReplayService replays;
    private final FedTextQueryService textQuery;
    private final QeBacktest backtest;
    private final Clock clock;

    @Autowired
    QeRadarService(
            LiquidityThresholdService thresholds,
            QeRadarAlertRepository alertRepo,
            QeRadarData data,
            QeAssessmentService assessment,
            QeReplayService replays,
            FedTextQueryService textQuery,
            QeBacktest backtest,
            Clock clock) {
        this.thresholds = thresholds;
        this.alertRepo = alertRepo;
        this.data = data;
        this.assessment = assessment;
        this.replays = replays;
        this.textQuery = textQuery;
        this.backtest = backtest;
        this.clock = clock;
    }

    /** Wires the parts by hand (tests). */
    QeRadarService(
            LiquidityCalcService calc,
            LiquidityThresholdService thresholds,
            FedTextEventRepository textRepo,
            QeRadarAlertRepository alertRepo,
            AppConfigService config,
            ObjectMapper mapper,
            Clock clock) {
        this(
                thresholds,
                alertRepo,
                new QeRadarData(calc, textRepo, config),
                new QeAssessmentService(),
                clock,
                calc,
                textRepo,
                mapper);
    }

    private QeRadarService(
            LiquidityThresholdService thresholds,
            QeRadarAlertRepository alertRepo,
            QeRadarData data,
            QeAssessmentService assessment,
            Clock clock,
            LiquidityCalcService calc,
            FedTextEventRepository textRepo,
            ObjectMapper mapper) {
        this(thresholds, alertRepo, data, assessment, new QeBacktest(assessment), clock, calc, textRepo, mapper);
    }

    private QeRadarService(
            LiquidityThresholdService thresholds,
            QeRadarAlertRepository alertRepo,
            QeRadarData data,
            QeAssessmentService assessment,
            QeBacktest backtest,
            Clock clock,
            LiquidityCalcService calc,
            FedTextEventRepository textRepo,
            ObjectMapper mapper) {
        this(
                thresholds,
                alertRepo,
                data,
                assessment,
                new QeReplayService(calc, textRepo, assessment, backtest),
                new FedTextQueryService(textRepo, mapper),
                backtest,
                clock);
    }

    // ---- current radar ----

    /** The last computed radar; reused until the day changes, a sync finishes, or thresholds / the FRED key change (L-B1). */
    private record CachedRadar(LocalDate day, Map<String, ThresholdRule> rules, boolean fred, RadarView view) {}

    private record CachedBacktest(
            LocalDate day, Map<String, ThresholdRule> rules, boolean fred, QeBacktest.Summary summary) {}

    private volatile CachedRadar cached;
    private volatile CachedBacktest cachedBacktest;

    @EventListener
    public void onSyncFinished(LiquiditySyncFinishedEvent event) {
        cached = null;
        cachedBacktest = null;
        cachedData = null;
    }

    private record CachedData(LocalDate day, QeRadarData.Data data) {}

    private volatile CachedData cachedData;

    /**
     * Today's inputs, loaded once per day / sync and shared by the radar, the back-test and the stage history: loading every series
     * from 2007 takes seconds, the maths on it milliseconds.
     */
    private QeRadarData.Data loadToday(LocalDate today) {
        CachedData hit = cachedData;
        if (hit != null && hit.day().equals(today)) return hit.data();
        QeRadarData.Data loaded = data.load(today);
        cachedData = new CachedData(today, loaded);
        return loaded;
    }

    /** The unread count changes whenever an alert is read, so it is never taken from the cache. */
    public RadarView current() {
        LocalDate today = MarketDates.today(clock);
        Map<String, ThresholdRule> rules = thresholds.effectiveRules();
        boolean fred = data.fredConfigured();
        CachedRadar hit = cached;
        boolean reuse = hit != null
                && hit.day().equals(today)
                && hit.fred() == fred
                && hit.rules().equals(rules);
        RadarView view = reuse ? hit.view() : compute(today, rules, fred);
        if (!reuse) cached = new CachedRadar(today, rules, fred, view);
        long unread = alertRepo.countByAcknowledgedFalse();
        return new RadarView(
                view.asOf(),
                view.stage(),
                view.likelihood(),
                view.nextSteps(),
                view.layers(),
                view.latestTexts(),
                unread,
                view.fredConfigured());
    }

    private RadarView compute(LocalDate today, Map<String, ThresholdRule> rules, boolean fred) {
        QeRadarData.Data loaded = loadToday(today);
        Assessment a = assessment.assess(loaded, today, rules, fred);

        StageView stage = new StageView(
                a.stage().level(),
                a.stage().name(),
                a.stage().triggers(),
                assessment.sinceOf(loaded, today, rules, a.stage().level()),
                a.announced());

        LocalDate cardsFrom = today.minusDays(CARD_HISTORY_DAYS);
        String iorb = data.iorbWarning(today);
        List<Card> pressure = new ArrayList<>(cards(PRESSURE, 1, loaded, cardsFrom, rules, fred, today));
        if (iorb != null)
            pressure.replaceAll(c -> LiquidityDashboardService.usesIorb(c.code()) ? c.withWarning(iorb) : c);
        List<Card> intent = new ArrayList<>(cards(INTENT, 2, loaded, cardsFrom, rules, fred, today));
        intent.add(textCard(a.text(), today));
        List<Card> action = cards(ACTION, 3, loaded, cardsFrom, rules, fred, today);

        LocalDate asOf = action.stream()
                .filter(c -> c.latest() != null)
                .map(c -> c.latest().date())
                .max(Comparator.naturalOrder())
                .orElse(null);
        List<TextSummary> latest = loaded.texts().stream()
                .limit(LATEST_TEXTS)
                .map(FedTextQueryService::toSummary)
                .toList();
        return new RadarView(
                asOf,
                stage,
                new LikelihoodView(
                        a.likelihood().level().name(),
                        a.likelihood().reasons(),
                        a.likelihood().groups()),
                a.nextSteps(),
                new Layers(pressure, intent, action),
                latest,
                0,
                fred);
    }

    /** Stage, likelihood and next steps as of {@code date}, using only data and texts up to that date. */
    public Assessment assessAt(LocalDate date) {
        return assessment.assess(data.load(date), date, thresholds.effectiveRules(), data.fredConfigured());
    }

    /**
     * The radar part of a weekly report: the stage and likelihood at {@code weekEnd} plus the stage runs of the {@code weeks} weeks
     * before it, all from the data known at {@code weekEnd}, so a frozen snapshot shows what the radar said that week.
     */
    public record WeeklyRadar(
            LocalDate asOf,
            int level,
            String name,
            LocalDate since,
            String likelihood,
            List<QeLikelihood.GroupState> groups,
            List<StageBand> history) {}

    public WeeklyRadar weekly(LocalDate weekEnd, int weeks) {
        Map<String, ThresholdRule> rules = thresholds.effectiveRules();
        QeRadarData.Data loaded = data.load(weekEnd);
        Assessment a = assessment.assess(loaded, weekEnd, rules, data.fredConfigured());
        List<StageBand> history = assessment.history(loaded, weekEnd.minusWeeks(weeks), weekEnd, rules, true).stream()
                .map(s -> new StageBand(s.from(), s.to(), s.level()))
                .toList();
        return new WeeklyRadar(
                weekEnd,
                a.stage().level(),
                a.stage().name(),
                assessment.sinceOf(loaded, weekEnd, rules, a.stage().level()),
                a.likelihood().level().name(),
                a.likelihood().groups(),
                history);
    }

    private static Card textCard(TextSignal text, LocalDate today) {
        SeriesPoint latest = text.doc() == null
                ? null
                : new SeriesPoint(text.doc().getDocDate(), text.doc().getStance());
        return new Card(
                QeAssessmentService.TEXT_SIGNAL,
                "联储文本信号",
                "stance",
                2,
                latest,
                null,
                null,
                null,
                text.status(),
                LiquidityStatus.NONE,
                null,
                List.of(),
                false,
                latest == null ? null : Freshness.of(latest.date(), today, null),
                null,
                List.of(LiquiditySource.FEDTEXT.name()),
                "近 " + QeAssessmentService.TEXT_SIGNAL_DAYS + " 天 FOMC 声明 / 实施细则的关键词分类；数值为最新一篇的立场分（正 = 偏宽松）"
                        + (text.sentence() == null ? "" : "。触发句（" + text.doc().getDocDate() + "）：" + text.sentence()),
                null);
    }

    private static List<Card> cards(
            List<String> codes,
            int row,
            QeRadarData.Data data,
            LocalDate from,
            Map<String, ThresholdRule> rules,
            boolean fred,
            LocalDate today) {
        List<Card> out = new ArrayList<>();
        for (String code : codes) {
            List<SeriesPoint> points = data.series().getOrDefault(code, List.of()).stream()
                    .filter(p -> !p.date().isBefore(from))
                    .toList();
            out.add(LiquidityDashboardService.buildCard(
                    LiquiditySeries.find(code).orElseThrow(), row, points, rules.get(code), fred, today));
        }
        return out;
    }

    // ---- stage history, texts, replays ----

    public List<Segment> stageHistory(LocalDate from) {
        LocalDate today = MarketDates.today(clock);
        return assessment.history(loadToday(today), from, today, thresholds.effectiveRules(), false);
    }

    public List<TextSummary> texts(int limit) {
        return textQuery.texts(limit);
    }

    public TextDetail text(Long id) {
        return textQuery.text(id);
    }

    public List<QeEpisodes.Episode> episodes() {
        return QeEpisodes.ALL;
    }

    public Replay replay(String id) {
        LocalDate today = MarketDates.today(clock);
        QeEpisodes.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "未知事件: " + id));
        return replays.replay(id, today, thresholds.effectiveRules(), data.fredConfigured(), loadToday(today));
    }

    /** The back-test over every episode with the current thresholds; cached like the radar (it runs ~2 000 assessments). */
    public QeBacktest.Summary backtest() {
        LocalDate today = MarketDates.today(clock);
        Map<String, ThresholdRule> rules = thresholds.effectiveRules();
        boolean fred = data.fredConfigured();
        CachedBacktest hit = cachedBacktest;
        if (hit != null
                && hit.day().equals(today)
                && hit.fred() == fred
                && hit.rules().equals(rules)) return hit.summary();
        QeBacktest.Summary summary = backtest.run(loadToday(today), today, rules, fred);
        cachedBacktest = new CachedBacktest(today, rules, fred, summary);
        return summary;
    }

    public EngineParams engineParams() {
        Map<String, List<String>> groups = new java.util.LinkedHashMap<>();
        for (QeLikelihood.Group g : QeLikelihood.Group.values()) {
            List<String> codes = new ArrayList<>(PRESSURE);
            codes.addAll(INTENT);
            codes.add(QeAssessmentService.TEXT_SIGNAL);
            groups.put(
                    g.label(),
                    codes.stream().filter(c -> QeLikelihood.GROUPS.get(c) == g).toList());
        }
        List<EngineParam> params = new ArrayList<>(QeStageEngine.params());
        params.addAll(QeAssessmentService.params());
        return new EngineParams(params, groups, QeLikelihood.RULE_TEXT);
    }
}
