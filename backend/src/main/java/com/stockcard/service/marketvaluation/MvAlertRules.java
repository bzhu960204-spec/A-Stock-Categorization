package com.stockcard.service.marketvaluation;

import java.time.LocalDate;

/**
 * The state machine of a valuation alert rule (stage 5), as pure functions. Thresholds have a hysteresis band so a value hovering
 * around the line does not flip every day, and a new state has to be seen on two different days (two syncs) before it counts.
 */
final class MvAlertRules {

    static final String ON = "ON";
    static final String OFF = "OFF";

    private MvAlertRules() {}

    /** ABOVE: on at {@code value >= threshold}, off again only below {@code threshold - hysteresis}; BELOW mirrors it. */
    static String thresholdState(String ruleType, double threshold, double hysteresis, String confirmed, double value) {
        boolean wasOn = ON.equals(confirmed);
        boolean on = switch (ruleType) {
            case "ABOVE" -> wasOn ? value >= threshold - hysteresis : value >= threshold;
            case "BELOW" -> wasOn ? value <= threshold + hysteresis : value < threshold;
            default -> throw new IllegalArgumentException("不是阈值规则: " + ruleType);
        };
        return on ? ON : OFF;
    }

    /** The thermometer level, kept until the value is {@code hysteresis} points outside the confirmed level's range. */
    static String levelState(String confirmed, double value, double hysteresis) {
        double[] range = confirmed == null ? null : range(confirmed);
        if (range != null && value >= range[0] - hysteresis && value < range[1] + hysteresis) return confirmed;
        return MvStatsService.level(value);
    }

    /** [from, to) of a thermometer level (see {@link MvStatsService#level}); null for an unknown name. */
    static double[] range(String level) {
        return switch (level) {
            case "极便宜" -> new double[] {Double.NEGATIVE_INFINITY, 20};
            case "偏便宜" -> new double[] {20, 40};
            case "中性" -> new double[] {40, 60};
            case "偏贵" -> new double[] {60, 80};
            case "昂贵" -> new double[] {80, 95};
            case "历史极端" -> new double[] {95, Double.POSITIVE_INFINITY};
            default -> null;
        };
    }

    /** The rule's state after one evaluation; {@code changedFrom} is the previous confirmed state when a change was just confirmed. */
    record Step(String confirmed, String pending, String changedFrom) {}

    /**
     * The first evaluation only records the state (no alert for "it was already like this"). A different state becomes pending and
     * is confirmed when it is still the state on a later day; going back to the confirmed state drops the pending one.
     */
    static Step debounce(String confirmed, String pending, String current, LocalDate today) {
        if (confirmed == null) return new Step(current, null, null);
        if (current.equals(confirmed)) return new Step(confirmed, null, null);
        String[] parts = pending == null ? new String[0] : pending.split("\\|", 2);
        if (parts.length == 2 && parts[0].equals(current)) {
            return LocalDate.parse(parts[1]).isBefore(today)
                    ? new Step(current, null, confirmed)
                    : new Step(confirmed, pending, null);
        }
        return new Step(confirmed, current + "|" + today, null);
    }
}
