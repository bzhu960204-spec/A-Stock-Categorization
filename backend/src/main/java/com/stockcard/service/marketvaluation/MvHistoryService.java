package com.stockcard.service.marketvaluation;

import com.stockcard.service.AppConfigService;
import com.stockcard.service.common.MarketDates;
import com.stockcard.service.common.SeriesPoint;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * The thermometer through time (V-U3) and what followed: month-end temperatures recomputed with today's data, the S&P 500 real total
 * return over the next 1 / 3 / 5 / 10 years grouped by temperature band, the same for CAPE alone over 130+ years, and the
 * CAPE-implied 10-year return.
 * <p>
 * Returns are real because multpl's monthly EPS table is inflation-adjusted to today's dollars: PE x EPS is the real (monthly average)
 * price, and adding one twelfth of the dividend yield each month gives a real total return index back to 1871.
 */
@Service
public class MvHistoryService {

    public record TemperaturePoint(LocalDate date, double value, int used, boolean conclusive) {}

    /** Annualised forward real total return (%) of the months in one band; null statistics when no month has the full horizon yet. */
    public record ForwardStats(int years, int n, Double mean, Double median, Double min, Double max) {}

    /** {@code current}: today's reading falls in this band. */
    public record Band(String label, double from, double to, int months, List<ForwardStats> forward, boolean current) {}

    /**
     * {@code bands}: the thermometer (only months with a conclusive reading); {@code capeBands}: CAPE's percentile in its trailing 20
     * years, from {@link #CAPE_BANDS_FROM}, as a long-history check. {@code returnsThrough}: the last month of the return index.
     */
    public record TemperatureHistory(
            String window,
            List<TemperaturePoint> points,
            List<Band> bands,
            List<Band> capeBands,
            Double capePercentile,
            LocalDate returnsThrough,
            List<String> notes) {}

    /**
     * The implied 10-year return (% a year): {@code earningsYield} = 1 / CAPE (real), plus breakeven inflation for a nominal figure;
     * {@code regression*}: the historical fit of the following 10-year real total return on ln(CAPE), with a ±1 residual-SD range.
     */
    public record ImpliedReturn(
            LocalDate date,
            Double cape,
            Double earningsYield,
            Double breakevenInflation,
            Double earningsYieldNominal,
            Double regression,
            Double regressionLow,
            Double regressionHigh,
            Double regressionR2,
            Integer regressionMonths,
            LocalDate regressionFrom,
            LocalDate regressionTo,
            Double historicalMean,
            List<String> notes) {}

    static final int[] HORIZONS = {1, 3, 5, 10};
    /** The thermometer's levels (see {@link MvStatsService#level}). */
    static final double[] TEMPERATURE_EDGES = {0, 20, 40, 60, 80, 95, 100};

    static final double[] CAPE_EDGES = {0, 20, 40, 60, 80, 100};
    static final LocalDate HISTORY_START = LocalDate.of(1990, 1, 1);
    /** CAPE starts in 1871; the first 20-year ranking window is complete in 1891. */
    static final LocalDate CAPE_BANDS_FROM = LocalDate.of(1891, 1, 1);

    static final int CAPE_RANK_MONTHS = 240;
    static final int REGRESSION_YEARS = 10;
    static final int MIN_REGRESSION_MONTHS = 120;
    private static final LocalDate EARLIEST = LocalDate.of(1800, 1, 1);
    private static final List<String> TEMPERATURE_CODES = List.of(
            "SPX_CAPE_D", "BUFFETT_D", "SPX_PS_D", "FS_FWD_PE", "ERP_REAL_D", "SPX_CAPE", "BUFFETT_Q", "SPX_PS");

    private final MvCalcService calc;
    private final MvStatsService stats;
    private final AppConfigService config;
    private final Clock clock;

    public MvHistoryService(MvCalcService calc, MvStatsService stats, AppConfigService config, Clock clock) {
        this.calc = calc;
        this.stats = stats;
        this.config = config;
        this.clock = clock;
    }

    private record Key(String window, LocalDate day, boolean fred) {}

    private final Map<Key, TemperatureHistory> historyCache = new ConcurrentHashMap<>();
    private final Map<LocalDate, ImpliedReturn> impliedCache = new ConcurrentHashMap<>();

    @EventListener
    public void onSyncFinished(MvSyncFinishedEvent event) {
        clearCaches();
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void onManualDataChanged(MvManualDataChangedEvent event) {
        clearCaches();
    }

    private void clearCaches() {
        historyCache.clear();
        impliedCache.clear();
    }

    // ---------------------------------------------------------------- temperature history

    /** Recomputing ~440 month-ends takes several seconds, so the result is cached per window and day until the data changes. */
    public TemperatureHistory temperatureHistory(String windowText) {
        MvStatsService.Window window = MvStatsService.Window.parse(windowText);
        LocalDate today = MarketDates.today(clock);
        boolean fred = !config.resolveFredApiKey().isBlank();
        Key key = new Key(window.wire(), today, fred);
        TemperatureHistory hit = historyCache.get(key);
        if (hit != null) return hit;
        TemperatureHistory computed = computeHistory(window, today, fred);
        historyCache.keySet().removeIf(k -> !k.day().equals(today));
        historyCache.put(key, computed);
        return computed;
    }

    private TemperatureHistory computeHistory(MvStatsService.Window window, LocalDate today, boolean fred) {
        MvCalcService.Session session = calc.session();
        // Loading everything once up front lets every month-end trim the cached lists instead of deriving them again.
        for (String code : TEMPERATURE_CODES) session.get(code, EARLIEST);
        List<TemperaturePoint> points = new ArrayList<>();
        for (LocalDate d : monthEnds(HISTORY_START, today)) {
            MvStatsService.Temperature t = stats.temperature(session, window, d, fred);
            if (t.value() != null) points.add(new TemperaturePoint(d, round1(t.value()), t.used(), t.conclusive()));
        }
        NavigableMap<YearMonth, Double> index = realTotalReturn(session);
        TemperaturePoint last = points.isEmpty() ? null : points.get(points.size() - 1);
        Double currentTemperature = last != null && last.conclusive() ? last.value() : null;

        List<SeriesPoint> conclusive = points.stream()
                .filter(TemperaturePoint::conclusive)
                .map(p -> new SeriesPoint(p.date(), p.value()))
                .toList();
        List<Band> bands = bands(conclusive, index, TEMPERATURE_EDGES, currentTemperature, true);

        List<SeriesPoint> capeRanks =
                rollingPercentile(session.get("SPX_CAPE", EARLIEST), CAPE_RANK_MONTHS, CAPE_BANDS_FROM);
        Double capePercentile = currentCapePercentile(session, today);
        List<Band> capeBands = bands(capeRanks, index, CAPE_EDGES, capePercentile, false);

        List<String> notes = List.of(
                "每个月末用当前已入库的数据重算温度，分位窗口按该月末向前滚动；数据修订后的历史值可能与当时实际看到的不同",
                "远期回报为标普 500 实际全收益（剔除通胀、股息再投资）的年化值；温度分档只统计结论有效（≥ 3 个分量）的月份，约 2004 年起",
                "相邻月份的远期区间大量重叠，样本并不独立；温度分档的 10 年期只覆盖 2004–2016 年起步的少数几段行情，参考价值有限",
                "CAPE 分档：每月 CAPE 在此前 20 年月度值中的分位（" + CAPE_BANDS_FROM.getYear() + " 年起），用于长历史交叉验证");
        return new TemperatureHistory(
                window.wire(),
                List.copyOf(points),
                bands,
                capeBands,
                capePercentile == null ? null : round1(capePercentile),
                index.isEmpty() ? null : index.lastKey().atEndOfMonth(),
                notes);
    }

    /** Today's CAPE (daily estimate, else the monthly value) ranked among the last 20 years of monthly values. */
    private static Double currentCapePercentile(MvCalcService.Session session, LocalDate today) {
        SeriesPoint now = MvCalcService.asOf(session.get("SPX_CAPE_D", today.minusDays(30)), today);
        if (now == null) now = MvCalcService.asOf(session.get("SPX_CAPE", today.minusDays(120)), today);
        if (now == null) return null;
        List<SeriesPoint> base = MvStatsService.within(
                session.get("SPX_CAPE", EARLIEST), now.date().minusMonths(CAPE_RANK_MONTHS), now.date());
        return MvStatsService.percentile(base, now.value());
    }

    static List<LocalDate> monthEnds(LocalDate from, LocalDate to) {
        List<LocalDate> out = new ArrayList<>();
        for (YearMonth m = YearMonth.from(from); !m.atEndOfMonth().isAfter(to); m = m.plusMonths(1))
            out.add(m.atEndOfMonth());
        if (out.isEmpty() || out.get(out.size() - 1).isBefore(to)) out.add(to);
        return out;
    }

    /** Each monthly value's percentile among itself and the {@code months} values before it, from {@code from} on. */
    static List<SeriesPoint> rollingPercentile(List<SeriesPoint> monthly, int months, LocalDate from) {
        List<SeriesPoint> out = new ArrayList<>();
        for (int i = 0; i < monthly.size(); i++) {
            SeriesPoint p = monthly.get(i);
            if (p.date().isBefore(from)) continue;
            Double pct = MvStatsService.percentile(monthly.subList(Math.max(0, i - months), i + 1), p.value());
            if (pct != null) out.add(new SeriesPoint(p.date(), pct));
        }
        return out;
    }

    // ---------------------------------------------------------------- returns

    private static NavigableMap<YearMonth, Double> realTotalReturn(MvCalcService.Session session) {
        return totalReturnIndex(
                realPrice(session.get("SPX_PE", EARLIEST), session.get("SPX_EPS", EARLIEST)),
                session.get("SPX_DY", EARLIEST));
    }

    /**
     * The monthly real price: PE (multpl: monthly average price ÷ TTM EPS, dated the 1st) x the same month's inflation-adjusted EPS
     * (dated month-end). When multpl stops, SPX_EPS is extended by Shiller's nominal EPS; for the last few months the two
     * differ by the inflation since multpl's base month, which is negligible over these horizons.
     */
    static NavigableMap<YearMonth, Double> realPrice(List<SeriesPoint> pe, List<SeriesPoint> eps) {
        NavigableMap<YearMonth, Double> out = new TreeMap<>();
        for (SeriesPoint p : pe) {
            YearMonth m = YearMonth.from(p.date());
            SeriesPoint e = MvCalcService.asOf(eps, m.atEndOfMonth());
            if (e != null && YearMonth.from(e.date()).equals(m) && e.value() > 0 && p.value() > 0)
                out.put(m, p.value() * e.value());
        }
        return out;
    }

    /** Price change plus one twelfth of the month's trailing dividend yield, reinvested; the index starts at 100. */
    static NavigableMap<YearMonth, Double> totalReturnIndex(
            NavigableMap<YearMonth, Double> price, List<SeriesPoint> dividendYield) {
        NavigableMap<YearMonth, Double> out = new TreeMap<>();
        double index = 100;
        Double previous = null;
        for (Map.Entry<YearMonth, Double> e : price.entrySet()) {
            if (previous != null) {
                SeriesPoint dy = MvCalcService.asOf(dividendYield, e.getKey().atEndOfMonth(), 70);
                index *= e.getValue() / previous + (dy == null ? 0 : dy.value() / 1200);
            }
            out.put(e.getKey(), index);
            previous = e.getValue();
        }
        return out;
    }

    /** Annualised return (%) from {@code date}'s month to the same month {@code years} later; null without both ends. */
    static Double forwardReturn(Map<YearMonth, Double> index, LocalDate date, int years) {
        Double start = index.get(YearMonth.from(date));
        Double end = index.get(YearMonth.from(date).plusYears(years));
        if (start == null || end == null) return null;
        return (Math.pow(end / start, 1.0 / years) - 1) * 100;
    }

    /**
     * Groups the readings by {@code edges} (the last band includes its upper edge) and summarises each band's forward returns.
     * {@code levelLabels} names the bands after the thermometer's levels, otherwise "a–b".
     */
    static List<Band> bands(
            List<SeriesPoint> readings,
            Map<YearMonth, Double> index,
            double[] edges,
            Double current,
            boolean levelLabels) {
        List<Band> out = new ArrayList<>();
        for (int b = 0; b + 1 < edges.length; b++) {
            double lo = edges[b];
            double hi = edges[b + 1];
            boolean lastBand = b + 2 == edges.length;
            List<SeriesPoint> in = readings.stream()
                    .filter(p -> inBand(p.value(), lo, hi, lastBand))
                    .toList();
            List<ForwardStats> forward = new ArrayList<>();
            for (int years : HORIZONS) {
                double[] r = in.stream()
                        .map(p -> forwardReturn(index, p.date(), years))
                        .filter(v -> v != null)
                        .mapToDouble(Double::doubleValue)
                        .sorted()
                        .toArray();
                forward.add(
                        r.length == 0
                                ? new ForwardStats(years, 0, null, null, null, null)
                                : new ForwardStats(
                                        years,
                                        r.length,
                                        round1(Arrays.stream(r).average().orElse(0)),
                                        round1(median(r)),
                                        round1(r[0]),
                                        round1(r[r.length - 1])));
            }
            String label = levelLabels ? MvStatsService.level(lo) : (int) lo + "–" + (int) hi;
            out.add(new Band(label, lo, hi, in.size(), forward, current != null && inBand(current, lo, hi, lastBand)));
        }
        return out;
    }

    private static boolean inBand(double v, double lo, double hi, boolean lastBand) {
        return v >= lo && (v < hi || lastBand && v <= hi);
    }

    private static double median(double[] sorted) {
        int n = sorted.length;
        return n % 2 == 1 ? sorted[n / 2] : (sorted[n / 2 - 1] + sorted[n / 2]) / 2;
    }

    // ---------------------------------------------------------------- implied 10-year return

    public ImpliedReturn impliedReturn() {
        LocalDate today = MarketDates.today(clock);
        ImpliedReturn hit = impliedCache.get(today);
        if (hit != null) return hit;
        ImpliedReturn computed = computeImplied(calc.session(), today);
        impliedCache.keySet().removeIf(d -> !d.equals(today));
        impliedCache.put(today, computed);
        return computed;
    }

    /** One month of history: ln(CAPE) and the following 10-year annualised real total return. */
    record Sample(LocalDate date, double logCape, double forward) {}

    record Fit(
            double intercept,
            double slope,
            double r2,
            double residualSd,
            double meanForward,
            int n,
            LocalDate from,
            LocalDate to) {
        double predict(double logCape) {
            return intercept + slope * logCape;
        }
    }

    private ImpliedReturn computeImplied(MvCalcService.Session session, LocalDate today) {
        SeriesPoint cape = MvCalcService.asOf(session.get("SPX_CAPE_D", today.minusDays(30)), today);
        if (cape == null) cape = MvCalcService.asOf(session.get("SPX_CAPE", today.minusDays(120)), today);
        SeriesPoint ust = MvCalcService.asOf(session.get("UST10Y", today.minusDays(30)), today, 10);
        SeriesPoint tips = MvCalcService.asOf(session.get("TIPS10Y", today.minusDays(30)), today, 10);
        Double breakeven = ust == null || tips == null ? null : round2(ust.value() - tips.value());
        Double earningsYield = cape == null ? null : round2(100 / cape.value());
        Double nominal = earningsYield == null || breakeven == null ? null : round2(earningsYield + breakeven);

        Fit fit = fit(samples(session.get("SPX_CAPE", EARLIEST), realTotalReturn(session)));
        Double reg = null, low = null, high = null;
        if (fit != null && cape != null) {
            double v = fit.predict(Math.log(cape.value()));
            reg = round2(v);
            low = round2(v - fit.residualSd());
            high = round2(v + fit.residualSd());
        }
        List<String> notes = List.of(
                "盈利收益率法：1 / CAPE 近似未来 10 年的年化实际回报（假设估值不变、盈利随经济增长）；加 10 年盈亏平衡通胀（10 年国债 − TIPS）得到名义值",
                "回归法：用历史上每个月的 ln(CAPE) 拟合随后 10 年的年化实际全收益；区间为 ±1 个残差标准差，约 2/3 的历史样本落在其中",
                "两种方法都只看估值，不预测盈利或利率；R² 说明 CAPE 只能解释一部分 10 年回报的差异");
        return new ImpliedReturn(
                cape == null ? null : cape.date(),
                cape == null ? null : round2(cape.value()),
                earningsYield,
                breakeven,
                nominal,
                reg,
                low,
                high,
                fit == null ? null : round2(fit.r2()),
                fit == null ? null : fit.n(),
                fit == null ? null : fit.from(),
                fit == null ? null : fit.to(),
                fit == null ? null : round2(fit.meanForward()),
                notes);
    }

    static List<Sample> samples(List<SeriesPoint> monthlyCape, Map<YearMonth, Double> index) {
        List<Sample> out = new ArrayList<>();
        for (SeriesPoint c : monthlyCape) {
            Double r = forwardReturn(index, c.date(), REGRESSION_YEARS);
            if (r != null && c.value() > 0) out.add(new Sample(c.date(), Math.log(c.value()), r));
        }
        return out;
    }

    /** Ordinary least squares of the forward return on ln(CAPE); null with fewer than {@link #MIN_REGRESSION_MONTHS} months. */
    static Fit fit(List<Sample> samples) {
        int n = samples.size();
        if (n < MIN_REGRESSION_MONTHS) return null;
        double mx = 0, my = 0;
        for (Sample s : samples) {
            mx += s.logCape();
            my += s.forward();
        }
        mx /= n;
        my /= n;
        double sxx = 0, sxy = 0, syy = 0;
        for (Sample s : samples) {
            sxx += (s.logCape() - mx) * (s.logCape() - mx);
            sxy += (s.logCape() - mx) * (s.forward() - my);
            syy += (s.forward() - my) * (s.forward() - my);
        }
        if (sxx == 0 || syy == 0) return null;
        double slope = sxy / sxx;
        double intercept = my - slope * mx;
        double ssr = 0;
        for (Sample s : samples) {
            double e = s.forward() - (intercept + slope * s.logCape());
            ssr += e * e;
        }
        return new Fit(
                intercept,
                slope,
                1 - ssr / syy,
                Math.sqrt(ssr / (n - 2)),
                my,
                n,
                samples.get(0).date(),
                samples.get(n - 1).date());
    }

    private static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }

    private static double round2(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
