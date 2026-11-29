package com.stockcard.service.liquidity.qe;

import com.stockcard.service.liquidity.LiquidityStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * How likely the Fed is to move up the ladder, from the pressure and intent indicators (qe-radar §3.6, §3.7). Pure.
 * <p>
 * Counted per group, not per indicator (L-D3): STLFSI4, NFCI, VIX and HY OAS all measure the same financial stress, and the reserve
 * ratio and the two repo spreads the same funding shortage, so several of them turning red at once is one signal, not several.
 */
public final class QeLikelihood {

    public enum Level {
        LOW,
        MEDIUM,
        HIGH
    }

    /** The indicator groups; a pressure group takes its worst member, the intent group needs agreement (see {@link #intentStatus}). */
    public enum Group {
        FIN_STRESS("金融压力", true),
        FUNDING("资金面", true),
        MACRO("宏观", true),
        INTENT("意图", false);

        private final String label;
        private final boolean pressure;

        Group(String label, boolean pressure) {
            this.label = label;
            this.pressure = pressure;
        }

        public String label() {
            return label;
        }

        public boolean pressure() {
            return pressure;
        }
    }

    /** Which group each radar indicator belongs to; the radar's pressure / intent lists must all be here. */
    public static final Map<String, Group> GROUPS = Map.ofEntries(
            Map.entry("STLFSI4", Group.FIN_STRESS),
            Map.entry("NFCI", Group.FIN_STRESS),
            Map.entry("VIX", Group.FIN_STRESS),
            Map.entry("HY_OAS", Group.FIN_STRESS),
            Map.entry("SOFR_IORB", Group.FUNDING),
            Map.entry("SOFR99_IORB", Group.FUNDING),
            Map.entry("LIQ_RATIO", Group.FUNDING),
            Map.entry("SAHM", Group.MACRO),
            Map.entry("CUT_PRICING", Group.INTENT),
            Map.entry("FFTR_HIGH", Group.INTENT),
            Map.entry("RATE_CHANGE_6M", Group.INTENT),
            Map.entry("TEXT_SIGNAL", Group.INTENT));

    /** The rule in words, for the UI (settings page, replay back-test). */
    public static final List<String> RULE_TEXT = List.of(
            "压力组（金融压力 / 资金面 / 宏观）取组内最差的指标；意图组 ≥ 1 个红且 ≥ 2 个黄以上为红，≥ 1 个红或 ≥ 2 个黄为黄",
            "高：≥ 2 个压力组为红，或 1 个压力组为红且意图组为红，或联储文本宣布购买长债 / MBS",
            "中：≥ 1 个压力组为红，或 ≥ 2 个压力组为黄以上，或意图组为红",
            "其余为低；无数据的指标不计入");

    /** One indicator's latest state. {@code NONE} (no data, no key, disabled) is never counted. */
    public record Signal(String code, Group group, LiquidityStatus status, String reason) {
        public boolean pressure() {
            return group.pressure();
        }

        boolean red() {
            return status == LiquidityStatus.RED;
        }

        boolean yellowOrWorse() {
            return status == LiquidityStatus.YELLOW || status == LiquidityStatus.RED;
        }
    }

    /** A group's state and the members at yellow or red. */
    public record GroupState(Group group, String name, LiquidityStatus status, List<String> flagged) {}

    public record Result(Level level, List<String> reasons, List<GroupState> groups) {}

    private QeLikelihood() {}

    public static Result assess(List<Signal> signals, boolean fredMissing) {
        List<GroupState> groups = new ArrayList<>();
        for (Group g : Group.values()) {
            List<Signal> members = signals.stream().filter(s -> s.group() == g).toList();
            LiquidityStatus status = g.pressure() ? worst(members) : intentStatus(members);
            groups.add(new GroupState(
                    g,
                    g.label(),
                    status,
                    members.stream()
                            .filter(Signal::yellowOrWorse)
                            .map(Signal::code)
                            .toList()));
        }
        long pressureRed = groups.stream()
                .filter(g -> g.group().pressure() && g.status() == LiquidityStatus.RED)
                .count();
        long pressureYellow = groups.stream()
                .filter(g -> g.group().pressure() && isYellowOrWorse(g.status()))
                .count();
        boolean intentRed =
                groups.stream().anyMatch(g -> g.group() == Group.INTENT && g.status() == LiquidityStatus.RED);
        boolean textRed = signals.stream().anyMatch(s -> s.code().equals("TEXT_SIGNAL") && s.red());

        Level level;
        if (pressureRed >= 2 || (pressureRed >= 1 && intentRed) || textRed) level = Level.HIGH;
        else if (pressureRed >= 1 || pressureYellow >= 2 || intentRed) level = Level.MEDIUM;
        else level = Level.LOW;

        List<String> reasons = new ArrayList<>();
        for (GroupState g : groups) {
            if (!isYellowOrWorse(g.status())) continue;
            String members = signals.stream()
                    .filter(s -> s.group() == g.group() && s.yellowOrWorse())
                    .map(Signal::reason)
                    .reduce((a, b) -> a + "、" + b)
                    .orElse("");
            reasons.add(g.name() + (g.status() == LiquidityStatus.RED ? "（红）" : "（黄）") + "：" + members);
        }
        if (fredMissing) reasons.add("缺少 FRED 数据，部分指标未计入");
        return new Result(level, reasons, groups);
    }

    private static LiquidityStatus worst(List<Signal> members) {
        LiquidityStatus out = LiquidityStatus.NONE;
        for (Signal s : members) out = LiquidityStatus.worse(out, s.status());
        return out;
    }

    /**
     * FFTR at the zero bound is "red" for years on end and only says the rate tool is used up, so one red intent indicator alone is
     * just yellow; it takes a red plus a second indicator at yellow or worse to make the intent group red.
     */
    static LiquidityStatus intentStatus(List<Signal> members) {
        long red = members.stream().filter(Signal::red).count();
        long yellowOrWorse = members.stream().filter(Signal::yellowOrWorse).count();
        if (red >= 1 && yellowOrWorse >= 2) return LiquidityStatus.RED;
        if (red >= 1 || yellowOrWorse >= 2) return LiquidityStatus.YELLOW;
        return members.stream().anyMatch(s -> s.status() != LiquidityStatus.NONE)
                ? LiquidityStatus.GREEN
                : LiquidityStatus.NONE;
    }

    private static boolean isYellowOrWorse(LiquidityStatus s) {
        return s == LiquidityStatus.YELLOW || s == LiquidityStatus.RED;
    }

    /** Heuristic hints for the next rung; several can apply at once. */
    public static List<String> nextSteps(int stageLevel, Map<String, LiquidityStatus> statuses, List<Signal> signals) {
        List<String> out = new ArrayList<>();
        if (stageLevel <= 2 && anyAtLeastYellow(statuses, "SOFR_IORB", "SOFR99_IORB", "LIQ_RATIO")) {
            out.add("L2：加大短债购买（技术性补准备金）");
        }
        if (anyRed(statuses, "STLFSI4", "VIX", "HY_OAS")) {
            out.add("L3：启用紧急工具（SRF / 贴现窗口 / 互换）");
        }
        boolean pressureRed = signals.stream().anyMatch(s -> s.pressure() && s.red());
        if (statuses.get("FFTR_HIGH") == LiquidityStatus.RED
                && (pressureRed || statuses.get("SAHM") == LiquidityStatus.RED)) {
            out.add("L4：QE（利率空间耗尽）");
        }
        if (out.isEmpty()) out.add("维持现状");
        return out;
    }

    private static boolean anyAtLeastYellow(Map<String, LiquidityStatus> statuses, String... codes) {
        for (String c : codes) {
            LiquidityStatus s = statuses.get(c);
            if (s == LiquidityStatus.YELLOW || s == LiquidityStatus.RED) return true;
        }
        return false;
    }

    private static boolean anyRed(Map<String, LiquidityStatus> statuses, String... codes) {
        for (String c : codes) {
            if (statuses.get(c) == LiquidityStatus.RED) return true;
        }
        return false;
    }
}
