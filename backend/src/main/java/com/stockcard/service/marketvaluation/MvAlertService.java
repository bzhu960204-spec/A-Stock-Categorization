package com.stockcard.service.marketvaluation;

import com.stockcard.entity.MvAlert;
import com.stockcard.entity.MvAlertRule;
import com.stockcard.entity.MvManualSeries;
import com.stockcard.repository.MvAlertRepository;
import com.stockcard.repository.MvAlertRuleRepository;
import com.stockcard.repository.MvManualSeriesRepository;
import com.stockcard.service.AppConfigService;
import com.stockcard.service.common.MarketDates;
import com.stockcard.service.common.SeriesPoint;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * Valuation alerts (stage 5): after every sync each enabled rule is evaluated against the thermometer (20-year window) or the
 * latest value of a series; a confirmed change raises an in-app alert, which the home page shows as a badge.
 */
@Service
public class MvAlertService {

    private static final Logger log = LoggerFactory.getLogger(MvAlertService.class);
    public static final String TEMPERATURE = "TEMPERATURE";
    /** The thermometer the rules watch; the overview's window switch is a per-browser view setting. */
    static final MvStatsService.Window WINDOW = MvStatsService.Window.Y20;

    private static final int VALUE_LOOKBACK_DAYS = 400;
    private static final int MAX_RULES = 50;

    /** A rule as the settings page shows it, with the value it currently sees. */
    public record RuleView(
            Long id,
            String ruleType,
            String seriesCode,
            String name,
            String unit,
            Double threshold,
            double hysteresis,
            boolean enabled,
            boolean builtin,
            String state,
            String pendingState,
            Double value,
            LocalDate valueDate) {}

    private final MvAlertRuleRepository ruleRepo;
    private final MvAlertRepository alertRepo;
    private final MvManualSeriesRepository manualRepo;
    private final MvCalcService calc;
    private final MvStatsService stats;
    private final AppConfigService config;
    private final TransactionOperations tx;
    private final Clock clock;

    @Autowired
    public MvAlertService(
            MvAlertRuleRepository ruleRepo,
            MvAlertRepository alertRepo,
            MvManualSeriesRepository manualRepo,
            MvCalcService calc,
            MvStatsService stats,
            AppConfigService config,
            PlatformTransactionManager txManager,
            Clock clock) {
        this(ruleRepo, alertRepo, manualRepo, calc, stats, config, new TransactionTemplate(txManager), clock);
    }

    /** Tests already run inside a transaction. */
    MvAlertService(
            MvAlertRuleRepository ruleRepo,
            MvAlertRepository alertRepo,
            MvManualSeriesRepository manualRepo,
            MvCalcService calc,
            MvStatsService stats,
            AppConfigService config,
            TransactionOperations tx,
            Clock clock) {
        this.ruleRepo = ruleRepo;
        this.alertRepo = alertRepo;
        this.manualRepo = manualRepo;
        this.calc = calc;
        this.stats = stats;
        this.config = config;
        this.tx = tx;
        this.clock = clock;
    }

    // ---- evaluation ----

    /** Runs on the sync thread and swallows every failure, so an alert problem never fails a sync. */
    @EventListener
    public void onSyncFinished(MvSyncFinishedEvent event) {
        try {
            evaluate();
        } catch (Exception e) {
            log.warn("Valuation alert evaluation failed: {}", e.getMessage());
        }
    }

    /** The current values of what the rules watch; null entries when there is nothing to judge (e.g. an inconclusive thermometer). */
    private record Reading(Double value, LocalDate date) {}

    void evaluate() {
        LocalDate today = MarketDates.today(clock);
        MvCalcService.Session session = calc.session();
        List<MvAlertRule> rules = ruleRepo.findAllByOrderByIdAsc().stream()
                .filter(MvAlertRule::isEnabled)
                .toList();
        if (rules.isEmpty()) return;
        MvStatsService.Temperature temperature = rules.stream().anyMatch(r -> TEMPERATURE.equals(r.getSeriesCode()))
                ? stats.temperature(
                        session, WINDOW, today, !config.resolveFredApiKey().isBlank())
                : null;
        tx.executeWithoutResult(status -> {
            for (MvAlertRule rule : rules) evaluate(rule, reading(rule, session, temperature, today), today);
        });
    }

    private Reading reading(
            MvAlertRule rule, MvCalcService.Session session, MvStatsService.Temperature temperature, LocalDate today) {
        if (TEMPERATURE.equals(rule.getSeriesCode())) {
            // Missing components can move the reading a lot; an inconclusive thermometer is not judged at all.
            return temperature == null || !temperature.conclusive() ? null : new Reading(temperature.value(), today);
        }
        try {
            SeriesPoint last =
                    MvCalcService.last(session.get(rule.getSeriesCode(), today.minusDays(VALUE_LOOKBACK_DAYS)));
            return last == null ? null : new Reading(last.value(), last.date());
        } catch (IllegalArgumentException e) {
            return null; // the series was deleted
        }
    }

    private void evaluate(MvAlertRule rule, Reading reading, LocalDate today) {
        if (reading == null || reading.value() == null) return;
        double v = reading.value();
        String current = "LEVEL_CHANGE".equals(rule.getRuleType())
                ? MvAlertRules.levelState(rule.getState(), v, rule.getHysteresis())
                : MvAlertRules.thresholdState(
                        rule.getRuleType(), rule.getThreshold(), rule.getHysteresis(), rule.getState(), v);
        MvAlertRules.Step step = MvAlertRules.debounce(rule.getState(), rule.getPendingState(), current, today);
        boolean changed = !java.util.Objects.equals(step.confirmed(), rule.getState())
                || !java.util.Objects.equals(step.pending(), rule.getPendingState());
        if (changed) {
            rule.setState(step.confirmed());
            rule.setPendingState(step.pending());
            rule.setUpdatedAt(LocalDateTime.now(clock));
            ruleRepo.save(rule);
        }
        if (step.changedFrom() != null) saveAlert(rule, step.changedFrom(), step.confirmed(), reading, today);
    }

    private void saveAlert(MvAlertRule rule, String from, String to, Reading reading, LocalDate today) {
        String name = nameOf(rule.getSeriesCode());
        String value = format(reading.value(), unitOf(rule.getSeriesCode()));
        String type;
        String title;
        if ("LEVEL_CHANGE".equals(rule.getRuleType())) {
            type = "LEVEL_CHANGE";
            title = name + "：" + from + " → " + to + "（" + value + "）";
        } else {
            boolean on = MvAlertRules.ON.equals(to);
            type = on ? "THRESHOLD_ON" : "THRESHOLD_OFF";
            String line = conditionText(rule);
            title = on
                    ? name + " " + (rule.getRuleType().equals("ABOVE") ? "升至 " : "降至 ") + value + "，" + line
                    : name + " 回到 " + value + "，解除「" + line + "」";
        }
        MvAlert alert = new MvAlert();
        alert.setRuleId(rule.getId());
        alert.setAlertType(type);
        alert.setTitle(title.length() > 200 ? title.substring(0, 200) : title);
        alert.setDetail("数据日期 " + reading.date() + (TEMPERATURE.equals(rule.getSeriesCode()) ? "；按 20 年分位窗口计算" : "")
                + "；连续两次同步确认后才提醒");
        alert.setRefDate(today);
        alert.setAcknowledged(false);
        alert.setCreatedAt(LocalDateTime.now(clock));
        alertRepo.save(alert);
    }

    static String conditionText(MvAlertRule rule) {
        if ("LEVEL_CHANGE".equals(rule.getRuleType())) return "温度跨档";
        String op = "ABOVE".equals(rule.getRuleType()) ? "≥ " : "< ";
        return op + trim(rule.getThreshold());
    }

    static String format(double v, String unit) {
        String n = String.format(Locale.ROOT, "%.2f", v);
        return switch (unit) {
            case "%" -> n + "%";
            case "x" -> n + "x";
            case "" -> n;
            default -> n + " " + unit;
        };
    }

    private static String trim(Double v) {
        if (v == null) return "—";
        return v == Math.rint(v) ? String.valueOf(v.longValue()) : String.valueOf(v);
    }

    private String nameOf(String code) {
        if (TEMPERATURE.equals(code)) return "估值温度";
        return MvCatalog.find(code)
                .map(MvCatalog.Info::name)
                .orElseGet(() ->
                        manualRepo.findById(code).map(MvManualSeries::getName).orElse(code));
    }

    private String unitOf(String code) {
        if (TEMPERATURE.equals(code)) return "";
        return MvCatalog.find(code)
                .map(MvCatalog.Info::unit)
                .orElseGet(() ->
                        manualRepo.findById(code).map(MvManualSeries::getUnit).orElse(""));
    }

    // ---- rules (REST) ----

    public List<RuleView> rules() {
        LocalDate today = MarketDates.today(clock);
        MvCalcService.Session session = calc.session();
        List<MvAlertRule> all = ruleRepo.findAllByOrderByIdAsc();
        MvStatsService.Temperature temperature = all.stream().anyMatch(r -> TEMPERATURE.equals(r.getSeriesCode()))
                ? stats.temperature(
                        session, WINDOW, today, !config.resolveFredApiKey().isBlank())
                : null;
        return all.stream()
                .map(r -> {
                    Reading reading = reading(r, session, temperature, today);
                    return new RuleView(
                            r.getId(),
                            r.getRuleType(),
                            r.getSeriesCode(),
                            nameOf(r.getSeriesCode()),
                            unitOf(r.getSeriesCode()),
                            r.getThreshold(),
                            r.getHysteresis(),
                            r.isEnabled(),
                            r.isBuiltin(),
                            r.getState(),
                            r.getPendingState(),
                            reading == null ? null : reading.value(),
                            reading == null ? null : reading.date());
                })
                .toList();
    }

    /** A user rule on any series: ABOVE / BELOW a threshold, with a hysteresis band. */
    @Transactional
    public MvAlertRule create(String seriesCode, String ruleType, Double threshold, Double hysteresis) {
        if (ruleRepo.count() >= MAX_RULES) throw new IllegalArgumentException("最多 " + MAX_RULES + " 条规则");
        String code = seriesCode == null ? "" : seriesCode.trim();
        boolean known = TEMPERATURE.equals(code) || MvCatalog.find(code).isPresent() || manualRepo.existsById(code);
        if (!known) throw new IllegalArgumentException("未知序列: " + code);
        MvAlertRule rule = new MvAlertRule();
        rule.setSeriesCode(code);
        rule.setRuleType(requireThresholdType(ruleType));
        rule.setBuiltin(false);
        rule.setEnabled(true);
        apply(rule, threshold, hysteresis);
        return ruleRepo.save(rule);
    }

    /** Changing the threshold or switching a rule back on starts its state afresh (no alert for the state it finds). */
    @Transactional
    public MvAlertRule update(Long id, Boolean enabled, Double threshold, Double hysteresis) {
        MvAlertRule rule = require(id);
        boolean levelRule = "LEVEL_CHANGE".equals(rule.getRuleType());
        if (!levelRule)
            apply(
                    rule,
                    threshold == null ? rule.getThreshold() : threshold,
                    hysteresis == null ? rule.getHysteresis() : hysteresis);
        else if (hysteresis != null) apply(rule, null, hysteresis);
        if (enabled != null) rule.setEnabled(enabled);
        rule.setState(null);
        rule.setPendingState(null);
        rule.setUpdatedAt(LocalDateTime.now(clock));
        return ruleRepo.save(rule);
    }

    @Transactional
    public void delete(Long id) {
        MvAlertRule rule = require(id);
        if (rule.isBuiltin()) throw new IllegalArgumentException("内置规则不能删除，可以停用");
        ruleRepo.delete(rule);
    }

    private void apply(MvAlertRule rule, Double threshold, Double hysteresis) {
        boolean levelRule = "LEVEL_CHANGE".equals(rule.getRuleType());
        if (!levelRule && (threshold == null || !Double.isFinite(threshold)))
            throw new IllegalArgumentException("threshold 必须是有效数字");
        double h = hysteresis == null ? 0 : hysteresis;
        if (!Double.isFinite(h) || h < 0) throw new IllegalArgumentException("hysteresis 不能为负数");
        if (!levelRule) rule.setThreshold(threshold);
        rule.setHysteresis(h);
        rule.setState(null);
        rule.setPendingState(null);
        rule.setUpdatedAt(LocalDateTime.now(clock));
    }

    private static String requireThresholdType(String type) {
        if (!"ABOVE".equals(type) && !"BELOW".equals(type))
            throw new IllegalArgumentException("ruleType 必须是 ABOVE 或 BELOW");
        return type;
    }

    private MvAlertRule require(Long id) {
        return ruleRepo.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "规则不存在"));
    }

    // ---- alerts (REST) ----

    public List<MvAlert> alerts(boolean unreadOnly, int limit) {
        PageRequest page = PageRequest.of(0, Math.max(1, Math.min(limit, 200)));
        return unreadOnly
                ? alertRepo.findByAcknowledgedFalseOrderByIdDesc(page)
                : alertRepo.findAllByOrderByIdDesc(page);
    }

    public long unreadCount() {
        return alertRepo.countByAcknowledgedFalse();
    }

    @Transactional
    public void acknowledge(Long id) {
        MvAlert alert =
                alertRepo.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "提醒不存在"));
        alert.setAcknowledged(true);
        alertRepo.save(alert);
    }

    @Transactional
    public int acknowledgeAll() {
        return alertRepo.acknowledgeAll();
    }
}
