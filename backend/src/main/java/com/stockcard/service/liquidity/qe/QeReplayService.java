package com.stockcard.service.liquidity.qe;

import com.stockcard.repository.FedTextEventRepository;
import com.stockcard.service.common.SeriesPoint;
import com.stockcard.service.liquidity.LiquidityCalcService;
import com.stockcard.service.liquidity.LiquiditySeries;
import com.stockcard.service.liquidity.LiquidityStatus;
import com.stockcard.service.liquidity.ThresholdRule;
import com.stockcard.service.liquidity.qe.QeRadarService.Lead;
import com.stockcard.service.liquidity.qe.QeRadarService.Replay;
import com.stockcard.service.liquidity.qe.QeRadarService.ReplayText;
import com.stockcard.service.liquidity.qe.QeRadarService.StageBand;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Historical replays: how the radar and its indicators behaved around each past easing episode (split out of QeRadarService, L-B6). */
@Component
class QeReplayService {

    /** Indicators the replay measures lead time for (every threshold in qe-radar §3.5 except the display-only net liquidity). */
    private static final List<String> LEAD_CODES = List.of(
            "STLFSI4",
            "NFCI",
            "VIX",
            "HY_OAS",
            "SAHM",
            "CUT_PRICING",
            "FFTR_HIGH",
            "RATE_CHANGE_6M",
            "SOMA_13W",
            "SOMA_LONG_13W",
            "QE_OPS_28D",
            "PRIMARY_CREDIT_4W",
            "CB_SWAPS_4W",
            "NONSEC_4W");

    private static final List<String> REPLAY_SERIES = List.of(
            "SOMA_TOTAL",
            "SOMA_LONG_13W",
            "NONSEC_ASSETS",
            "STLFSI4",
            "VIX",
            "HY_OAS",
            "CUT_PRICING",
            "FFTR_HIGH",
            "PRIMARY_CREDIT",
            "CB_SWAPS",
            "SRF_AMT");
    private static final int LEAD_WINDOW_DAYS = 180;

    private final LiquidityCalcService calc;
    private final FedTextEventRepository textRepo;
    private final QeAssessmentService assessment;
    private final QeBacktest backtest;

    QeReplayService(
            LiquidityCalcService calc,
            FedTextEventRepository textRepo,
            QeAssessmentService assessment,
            QeBacktest backtest) {
        this.calc = calc;
        this.textRepo = textRepo;
        this.assessment = assessment;
        this.backtest = backtest;
    }

    /** {@code loaded} may reach past the window: every evaluation only reads data and texts up to its own date. */
    Replay replay(String id, LocalDate today, Map<String, ThresholdRule> rules, boolean fred, QeRadarData.Data loaded) {
        QeEpisodes.Episode ep =
                QeEpisodes.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "未知事件: " + id));
        LocalDate from = ep.windowFrom();
        LocalDate to = ep.windowTo();
        LocalDate end = to.isAfter(today) ? today : to;
        LocalDate first = ep.keyDates().get(0);

        List<StageBand> stages = assessment.history(loaded, from, end, rules, false).stream()
                .map(s -> new StageBand(s.from(), s.to(), s.level()))
                .toList();

        Set<String> codes = new LinkedHashSet<>(REPLAY_SERIES);
        codes.addAll(LEAD_CODES);
        Map<String, List<SeriesPoint>> window = calc.getSeries(codes, from, end);

        Map<String, List<Object[]>> series = new LinkedHashMap<>();
        for (String code : REPLAY_SERIES) {
            List<SeriesPoint> points = window.getOrDefault(code, List.of());
            if (points.isEmpty()) continue;
            series.put(
                    code,
                    points.stream()
                            .map(p -> new Object[] {p.date().toString(), p.value()})
                            .toList());
        }

        List<Lead> leads = new ArrayList<>();
        for (String code : LEAD_CODES) {
            ThresholdRule rule = rules.get(code);
            if (rule == null) continue;
            LocalDate yellow = null;
            LocalDate red = null;
            for (SeriesPoint p : window.getOrDefault(code, List.of())) {
                if (p.date().isBefore(first.minusDays(LEAD_WINDOW_DAYS))
                        || p.date().isAfter(first)) continue;
                LiquidityStatus s = rule.evaluate(p.value());
                if (yellow == null && (s == LiquidityStatus.YELLOW || s == LiquidityStatus.RED)) yellow = p.date();
                if (red == null && s == LiquidityStatus.RED) red = p.date();
            }
            leads.add(new Lead(
                    code,
                    LiquiditySeries.find(code).map(LiquiditySeries::label).orElse(code),
                    yellow,
                    red,
                    yellow == null ? null : ChronoUnit.DAYS.between(yellow, first),
                    red == null ? null : ChronoUnit.DAYS.between(red, first)));
        }
        leads.sort(Comparator.comparing(Lead::leadDaysYellow, Comparator.nullsLast(Comparator.reverseOrder())));

        List<ReplayText> texts = textRepo.findByDocDateBetweenOrderByDocDateDescIdDesc(from, to).stream()
                .filter(s ->
                        !FedTextQueryService.categoriesOf(s.getCategories()).isEmpty())
                .map(s -> new ReplayText(
                        s.getId(), s.getDocDate(), s.getTitle(), FedTextQueryService.categoriesOf(s.getCategories())))
                .toList();
        return new Replay(ep, from, to, stages, series, leads, texts, backtest.episode(ep, loaded, end, rules, fred));
    }
}
