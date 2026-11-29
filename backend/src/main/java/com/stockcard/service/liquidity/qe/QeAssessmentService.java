package com.stockcard.service.liquidity.qe;

import com.stockcard.repository.FedTextEventRepository;
import com.stockcard.service.liquidity.LiquiditySeries;
import com.stockcard.service.liquidity.LiquidityStatus;
import com.stockcard.service.liquidity.ThresholdRule;
import com.stockcard.service.liquidity.qe.QeRadarService.Announced;
import com.stockcard.service.liquidity.qe.QeRadarService.Assessment;
import com.stockcard.service.liquidity.qe.QeRadarService.Segment;
import com.stockcard.service.liquidity.qe.QeRadarService.TextSignal;
import com.stockcard.service.liquidity.qe.QeStageEngine.StageResult;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Stage, likelihood, text signal and stage history on a date (split out of QeRadarService, L-B6). Pure apart from its inputs. */
@Component
class QeAssessmentService {

    static final String TEXT_SIGNAL = "TEXT_SIGNAL";
    static final int TEXT_SIGNAL_DAYS = 60;
    private static final int ANNOUNCED_QE_DAYS = 45;
    private static final int ANNOUNCED_EMERGENCY_DAYS = 14;

    static final int MAX_AGE_DAILY = 10;
    static final int MAX_AGE_WEEKLY = 21;
    static final int MAX_AGE_MONTHLY = 75;

    /**
     * The oldest a reading may be (relative to the evaluation date) and still count as a signal: a series that stopped updating must
     * not keep the radar red. Monthly series are dated the first of the month and published about a month later.
     */
    static int maxAgeDays(String code) {
        return switch (LiquiditySeries.find(code)
                .map(LiquiditySeries::frequency)
                .orElse(LiquiditySeries.Frequency.DAILY)) {
            case WEEKLY -> MAX_AGE_WEEKLY;
            case MONTHLY -> MAX_AGE_MONTHLY;
            default -> MAX_AGE_DAILY;
        };
    }

    /** The likelihood's fixed parameters, shown read-only in the settings next to the stage engine's (L-D8). */
    static List<QeRadarService.EngineParam> params() {
        return List.of(
                new QeRadarService.EngineParam("MAX_AGE_DAILY", "信号最大数据年龄（日频）", MAX_AGE_DAILY, "天", "超过即视为无数据，不计入可能性"),
                new QeRadarService.EngineParam("MAX_AGE_WEEKLY", "信号最大数据年龄（周频）", MAX_AGE_WEEKLY, "天", "同上"),
                new QeRadarService.EngineParam(
                        "MAX_AGE_MONTHLY", "信号最大数据年龄（月频）", MAX_AGE_MONTHLY, "天", "月频数据按月初记日期、约一个月后发布"),
                new QeRadarService.EngineParam(
                        "TEXT_SIGNAL_DAYS",
                        "联储文本信号窗口",
                        TEXT_SIGNAL_DAYS,
                        "天",
                        "近期声明 / 实施细则命中购买长债 / MBS 为红，命中短债购买、缩表结束、紧急工具、降息为黄"),
                new QeRadarService.EngineParam("ANNOUNCED_QE_DAYS", "“已宣布 QE”提示期", ANNOUNCED_QE_DAYS, "天", "只提示，不改变阶段"),
                new QeRadarService.EngineParam(
                        "ANNOUNCED_EMERGENCY_DAYS", "“已宣布紧急工具”提示期", ANNOUNCED_EMERGENCY_DAYS, "天", "只提示，不改变阶段"),
                new QeRadarService.EngineParam(
                        "LIQ_RATIO_FROM",
                        "准备金比例起算年份",
                        QeRadarService.LIQ_RATIO_FROM.getYear(),
                        "年",
                        "2018-04 之前没有“充裕准备金”框架，准备金比例不参与判断"));
    }

    Assessment assess(QeRadarData.Data data, LocalDate t, Map<String, ThresholdRule> rules, boolean fred) {
        StageResult stage = QeStageEngine.evaluate(data.inputs(), t, rules);

        List<QeLikelihood.Signal> signals = new ArrayList<>();
        Map<String, LiquidityStatus> statuses = new HashMap<>();
        for (String code : QeRadarService.PRESSURE) signals.add(signal(code, data, t, rules, statuses));
        for (String code : QeRadarService.INTENT) signals.add(signal(code, data, t, rules, statuses));
        TextSignal text = textSignal(data.texts(), t);
        signals.add(new QeLikelihood.Signal(TEXT_SIGNAL, QeLikelihood.Group.INTENT, text.status(), textReason(text)));
        statuses.put(TEXT_SIGNAL, text.status());

        QeLikelihood.Result likelihood = QeLikelihood.assess(signals, !fred);
        return new Assessment(
                t,
                stage,
                announced(data.texts(), t, stage.level()),
                likelihood,
                QeLikelihood.nextSteps(stage.level(), statuses, signals),
                signals,
                text);
    }

    private QeLikelihood.Signal signal(
            String code,
            QeRadarData.Data data,
            LocalDate t,
            Map<String, ThresholdRule> rules,
            Map<String, LiquidityStatus> statuses) {
        Map.Entry<LocalDate, Double> point =
                data.byDate().getOrDefault(code, new TreeMap<>()).floorEntry(t);
        if (point != null && point.getKey().isBefore(t.minusDays(maxAgeDays(code)))) point = null;
        ThresholdRule rule = rules.get(code);
        boolean comparable = !(code.equals("LIQ_RATIO") && t.isBefore(QeRadarService.LIQ_RATIO_FROM));
        LiquidityStatus status =
                point == null || rule == null || !comparable ? LiquidityStatus.NONE : rule.evaluate(point.getValue());
        statuses.put(code, status);
        String reason = point == null
                ? code
                : LiquiditySeries.find(code).map(LiquiditySeries::label).orElse(code) + " "
                        + format(
                                point.getValue(),
                                LiquiditySeries.find(code)
                                        .map(LiquiditySeries::unit)
                                        .orElse(""))
                        + (status == LiquidityStatus.RED ? "（红）" : "（黄）");
        return new QeLikelihood.Signal(code, QeLikelihood.GROUPS.get(code), status, reason);
    }

    private static final Set<String> YELLOW_TEXT =
            Set.of(FedTextClassifier.RMP, FedTextClassifier.QT_END, FedTextClassifier.EMERGENCY, FedTextClassifier.CUT);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_SENTENCE = 200;

    /** The Fed-text indicator: red = a purchase programme was announced, yellow = any other easing language, in the last 60 days. */
    static TextSignal textSignal(List<FedTextEventRepository.Summary> texts, LocalDate t) {
        List<FedTextEventRepository.Summary> window = texts.stream()
                .filter(s -> !s.getDocDate().isAfter(t) && !s.getDocDate().isBefore(t.minusDays(TEXT_SIGNAL_DAYS)))
                .filter(s -> !FedDocType.MINUTES.name().equals(s.getDocType()))
                .toList();
        if (window.isEmpty()) return new TextSignal(LiquidityStatus.NONE, null, List.of(), null);
        Set<String> categories = new LinkedHashSet<>();
        window.forEach(s -> categories.addAll(FedTextQueryService.categoriesOf(s.getCategories())));
        LiquidityStatus status = categories.contains(FedTextClassifier.QE_PURCHASE)
                ? LiquidityStatus.RED
                : categories.stream().anyMatch(YELLOW_TEXT::contains) ? LiquidityStatus.YELLOW : LiquidityStatus.GREEN;
        Set<String> decisive = status == LiquidityStatus.RED
                ? Set.of(FedTextClassifier.QE_PURCHASE)
                : status == LiquidityStatus.YELLOW ? YELLOW_TEXT : Set.of();
        // The newest document carrying the category that set the colour, else the newest classified one.
        FedTextEventRepository.Summary doc = window.stream()
                .filter(s -> FedTextQueryService.categoriesOf(s.getCategories()).stream()
                        .anyMatch(decisive::contains))
                .findFirst()
                .or(() -> window.stream()
                        .filter(s -> !FedTextQueryService.categoriesOf(s.getCategories())
                                .isEmpty())
                        .findFirst())
                .orElse(window.get(0));
        return new TextSignal(status, doc, List.copyOf(categories), hitSentence(doc, decisive));
    }

    /** The first stored hit sentence of {@code doc} in one of {@code categories}; null when there is none or the JSON is unreadable. */
    static String hitSentence(FedTextEventRepository.Summary doc, Set<String> categories) {
        if (doc == null
                || categories.isEmpty()
                || doc.getHits() == null
                || doc.getHits().isBlank()) return null;
        try {
            for (JsonNode hit : JSON.readTree(doc.getHits())) {
                if (categories.contains(hit.path("category").asString(""))) {
                    String s = hit.path("sentence").asString("");
                    if (!s.isBlank()) return s.length() <= MAX_SENTENCE ? s : s.substring(0, MAX_SENTENCE - 1) + "…";
                }
            }
        } catch (JacksonException e) {
            return null;
        }
        return null;
    }

    private static String textReason(TextSignal text) {
        String base = "联储文本（近 " + TEXT_SIGNAL_DAYS + " 天）命中 " + String.join("、", text.categories())
                + (text.status() == LiquidityStatus.RED ? "（红）" : "（黄）");
        if (text.sentence() == null || text.doc() == null) return base;
        return base + "：" + text.doc().getDocDate() + "「" + text.sentence() + "」";
    }

    /** "Announced, not yet executed": text says L4 / L3 but the data has not caught up. It never changes the level. */
    static Announced announced(List<FedTextEventRepository.Summary> texts, LocalDate t, int level) {
        if (level < 4) {
            Announced qe = newest(texts, t, ANNOUNCED_QE_DAYS, FedTextClassifier.QE_PURCHASE, 4);
            if (qe != null) return qe;
        }
        return level < 3 ? newest(texts, t, ANNOUNCED_EMERGENCY_DAYS, FedTextClassifier.EMERGENCY, 3) : null;
    }

    private static Announced newest(
            List<FedTextEventRepository.Summary> texts, LocalDate t, int days, String category, int level) {
        return texts.stream()
                .filter(s -> !s.getDocDate().isAfter(t) && !s.getDocDate().isBefore(t.minusDays(days)))
                .filter(s -> !FedDocType.MINUTES.name().equals(s.getDocType()))
                .filter(s -> FedTextQueryService.categoriesOf(s.getCategories()).contains(category))
                .findFirst()
                .map(s -> new Announced(level, s.getDocDate(), s.getTitle()))
                .orElse(null);
    }

    // ---- stage history ----

    /** The stage on every weekly SOMA date in {@code [from, to]}, merged into runs of the same level. */
    List<Segment> history(
            QeRadarData.Data data, LocalDate from, LocalDate to, Map<String, ThresholdRule> rules, boolean includeTo) {
        return segments(QeStageEngine.history(data.inputs(), evaluationDates(data, from, to, includeTo), rules));
    }

    /** Weekly SOMA dates that have a 13-week change, plus {@code to} itself when asked (so "today" can differ from the last week). */
    private static List<LocalDate> evaluationDates(
            QeRadarData.Data data, LocalDate from, LocalDate to, boolean includeTo) {
        List<LocalDate> dates = new ArrayList<>(
                data.inputs().soma13w().subMap(from, true, to, true).keySet());
        if (includeTo && (dates.isEmpty() || dates.get(dates.size() - 1).isBefore(to))) dates.add(to);
        return dates;
    }

    static List<Segment> segments(List<StageResult> results) {
        List<Segment> out = new ArrayList<>();
        for (StageResult r : results) {
            Segment last = out.isEmpty() ? null : out.get(out.size() - 1);
            if (last != null && last.level() == r.level()) {
                out.set(out.size() - 1, new Segment(last.from(), r.asOf(), last.level(), last.triggers()));
            } else {
                out.add(new Segment(r.asOf(), r.asOf(), r.level(), r.triggers()));
            }
        }
        return out;
    }

    /** Start of the unbroken run at {@code level} that ends at {@code today}. */
    LocalDate sinceOf(QeRadarData.Data data, LocalDate today, Map<String, ThresholdRule> rules, int level) {
        List<Segment> segs = history(data, QeRadarService.HISTORY_START, today, rules, true);
        if (segs.isEmpty()) return null;
        Segment last = segs.get(segs.size() - 1);
        return last.level() == level ? last.from() : today;
    }

    static String format(double v, String unit) {
        return switch (unit) {
            case "bp" -> String.format("%+.1fbp", v);
            case "%" -> String.format("%.2f%%", v);
            case "bn" -> String.format("%+.1f bn", v);
            default -> String.format("%.2f", v);
        };
    }
}
