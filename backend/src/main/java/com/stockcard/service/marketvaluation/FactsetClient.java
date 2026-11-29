package com.stockcard.service.marketvaluation;

import java.io.IOException;
import java.net.URI;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

/**
 * FactSet Earnings Insight: a weekly PDF with forward P/E, growth and revision data (design §3.1.4, §4.4). The client only downloads
 * and parses the weeks it is given; the bookkeeping of which weeks are done lives in {@link MvSyncService}.
 */
@Component
public class FactsetClient {

    private static final String BASE =
            "https://advantage.factset.com/hubfs/Website/Resources%20Section/Research%20Desk/Earnings%20Insight/";
    private static final DateTimeFormatter FILE_DATE = DateTimeFormatter.ofPattern("MMddyy");
    private static final int MAX_PAGES = 30;
    /**
     * Bumped whenever the patterns learn a new wording; PARSED weeks booked by an older version with missing fields are re-read
     * (see {@link FactsetBackfillPlanner}). 2 = tolerant forward P/E sentence, "estimated" growth, older beat wording.
     */
    public static final int PARSER_VERSION = 2;
    /** After this many NOT_FOUND weeks in a row, a known report is probed to tell "no report" from a server answering 404 to everything. */
    static final int NOT_FOUND_STREAK_CHECK = 2;

    static final String NO_VALUATION = "报告未含估值数据";

    /**
     * Outcome of one week: the file found (or not), how it parsed, and the observations to store. {@code missing} lists the fields
     * the parser did not find; {@code estimated} the values that are pre-season estimates rather than blended actuals.
     */
    public record WeekResult(
            LocalDate weekFriday,
            String status,
            LocalDate reportDate,
            String fileName,
            String fiscalQuarter,
            String message,
            Map<String, Double> values,
            List<String> missing,
            Set<String> estimated) {

        public WeekResult(
                LocalDate weekFriday,
                String status,
                LocalDate reportDate,
                String fileName,
                String fiscalQuarter,
                String message,
                Map<String, Double> values) {
            this(weekFriday, status, reportDate, fileName, fiscalQuarter, message, values, List.of(), Set.of());
        }
    }

    /**
     * {@code ok} is false when neither the forward P/E nor enough other figures could be read; {@code missing} lists absent fields
     * and {@code estimated} the fields taken from the pre-season "estimated" wording.
     */
    public record FactsetParse(
            boolean ok,
            Map<String, Double> values,
            String fiscalQuarter,
            List<String> missing,
            Double targetUpsidePct,
            Set<String> estimated) {}

    /** Every field the parser looks for, in reporting order (the field hit-rate table follows it). */
    public static final List<String> FIELDS = List.of(
            "FS_FWD_PE",
            "FS_FWD_PE_AVG5Y",
            "FS_FWD_PE_AVG10Y",
            "FS_TTM_PE",
            "FS_EPS_G_Q",
            "FS_REV_G_Q",
            "FS_BEAT_EPS",
            "FS_EPS_G_NY",
            "FS_REV_G_NY",
            "FS_TARGET",
            "FS_CLOSE");
    /** Only printed as a percentage once enough companies have reported, i.e. during earnings season. */
    public static final Set<String> SEASONAL_FIELDS = Set.of("FS_BEAT_EPS");
    /** Without the forward P/E a report still counts as parsed when at least this many other fields were found. */
    private static final int MIN_FIELDS_WITHOUT_PE = 3;

    /**
     * The value comes from the first "forward 12-month P/E ratio (for the S&P 500) is X" sentence; the averages from the text that
     * follows it, up to the trailing P/E sentence. Old reports put the close and EPS in parentheses and write "average of 15.1".
     */
    private static final Pattern FWD_PE = Pattern.compile(
            "forward 12-month P/E ratio (?:for the S&P 500 )?is (?:now )?(\\d+\\.\\d)\\b(.{0,400})",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern AVG5 =
            Pattern.compile("5-year average (?:of )?\\(?(\\d+\\.\\d)(?![\\d%])", Pattern.CASE_INSENSITIVE);
    private static final Pattern AVG10 =
            Pattern.compile("10-year average (?:of )?\\(?(\\d+\\.\\d)(?![\\d%])", Pattern.CASE_INSENSITIVE);
    private static final Pattern TTM_PE =
            Pattern.compile("trailing 12-month P/E ratio is (\\d+\\.\\d)", Pattern.CASE_INSENSITIVE);
    private static final String EPS_GROWTH_FORMAT =
            "For (Q[1-4] \\d{4}), the %s (?:\\(year-over-year\\) )?earnings (growth rate|decline) for the S&P 500 is (-?\\d+\\.\\d)%%";
    private static final String REV_GROWTH_FORMAT =
            "%s (?:\\(year-over-year\\) )?revenue (growth rate|decline) for (?:the )?(?:Q[1-4](?: \\d{4})?|(?:first|second|third|fourth) quarter) is (-?\\d+\\.\\d)%%";
    /** Blended (actuals + estimates) during the season, "estimated" before the first companies report. */
    private static final Pattern EPS_BLENDED =
            Pattern.compile(String.format(EPS_GROWTH_FORMAT, "blended"), Pattern.CASE_INSENSITIVE);

    private static final Pattern EPS_ESTIMATED =
            Pattern.compile(String.format(EPS_GROWTH_FORMAT, "estimated"), Pattern.CASE_INSENSITIVE);
    private static final Pattern REV_BLENDED =
            Pattern.compile(String.format(REV_GROWTH_FORMAT, "blended"), Pattern.CASE_INSENSITIVE);
    private static final Pattern REV_ESTIMATED =
            Pattern.compile(String.format(REV_GROWTH_FORMAT, "estimated"), Pattern.CASE_INSENSITIVE);
    /** Since 2018 "reported a positive EPS surprise"; 2017 reports say "have beat the mean EPS estimate". */
    private static final Pattern BEAT = Pattern.compile(
            "(\\d{1,3})% of (?:the )?S&P 500 companies (?:have )?(?:reported (?:a )?positive EPS surprises?|beat the mean EPS estimate)",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern NEXT_YEAR = Pattern.compile(
            "For CY ?(\\d{4}), analysts are projecting earnings growth of (-?\\d+\\.\\d)% and revenue growth of (-?\\d+\\.\\d)%",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern TARGET = Pattern.compile(
            "bottom-up target price for the S&P 500 is ([\\d,]+\\.\\d+), which is (-?\\d+\\.\\d)% (above|below) the closing price of ([\\d,]+\\.\\d+)",
            Pattern.CASE_INSENSITIVE);

    private final MvHttp http;

    public FactsetClient(MvHttp http) {
        this.http = http;
    }

    /**
     * Candidate file names for the week of Friday {@code friday}, in probing order: Friday, Thursday, then Wednesday (holiday weeks
     * such as July 4th publish early), each without and with the "A" suffix.
     */
    static List<String> candidateFileNames(LocalDate friday) {
        List<String> out = new ArrayList<>();
        for (int back = 0; back <= 2; back++) {
            String d = FILE_DATE.format(friday.minusDays(back));
            out.add("EarningsInsight_" + d + ".pdf");
            out.add("EarningsInsight_" + d + "A.pdf");
        }
        return out;
    }

    /** The date a candidate file name carries (MMddyy). */
    static LocalDate dateOf(String fileName) {
        return LocalDate.parse(
                fileName.substring("EarningsInsight_".length(), "EarningsInsight_".length() + 6), FILE_DATE);
    }

    /** Fridays from {@code from} up to and including {@code to}, newest first. */
    public static List<LocalDate> fridaysBetween(LocalDate from, LocalDate to) {
        List<LocalDate> out = new ArrayList<>();
        LocalDate d = to;
        while (d.getDayOfWeek() != DayOfWeek.FRIDAY) d = d.minusDays(1);
        for (; !d.isBefore(from); d = d.minusWeeks(1)) out.add(d);
        return out;
    }

    /**
     * Downloads and parses each week in order, handing every result to {@code sink} as soon as it is ready so that a failure
     * halfway keeps what was already done. A network error (not a 404) propagates and aborts the run.
     * <p>
     * NOT_FOUND results are held back: after {@link #NOT_FOUND_STREAK_CHECK} in a row, {@code knownFile} (a report that was parsed
     * before) is fetched again. If that answers 404 too, the server is failing rather than the weeks being empty (seen on
     * 2026-11-22, when ~100 existing reports were booked as NOT_FOUND), so the held weeks are dropped and the run fails.
     */
    public void fetchWeeks(
            List<LocalDate> weeks, MvSourceClient.SyncProgress progress, Consumer<WeekResult> sink, String knownFile) {
        fetchWeeks(weeks, progress, sink, knownFile, null);
    }

    /**
     * As above, but no new week is started once {@code budget} has elapsed (a slow link must not run into the sync's hard timeout,
     * which would lose the run's summary); returns how many weeks were handed to {@code sink}. Held NOT_FOUND weeks that were not
     * yet confirmed are dropped and probed again next run.
     */
    public int fetchWeeks(
            List<LocalDate> weeks,
            MvSourceClient.SyncProgress progress,
            Consumer<WeekResult> sink,
            String knownFile,
            Duration budget) {
        long deadline = budget == null ? Long.MAX_VALUE : System.nanoTime() + budget.toNanos();
        List<WeekResult> pending = new ArrayList<>();
        int done = 0;
        for (int i = 0; i < weeks.size(); i++) {
            if (System.nanoTime() > deadline) return done;
            LocalDate friday = weeks.get(i);
            progress.onStep(i + 1, weeks.size(), friday.toString());
            WeekResult result = fetchWeek(friday);
            if (!"NOT_FOUND".equals(result.status())) {
                pending.forEach(sink);
                done += pending.size() + 1;
                pending.clear();
                sink.accept(result);
                continue;
            }
            pending.add(result);
            if (pending.size() >= NOT_FOUND_STREAK_CHECK && knownFile != null) {
                if (http.getBytesOrNull(uriOf(knownFile)) == null) {
                    throw new IllegalStateException("FactSet 对已存在的报告 " + knownFile + " 也返回 404，疑似服务器临时故障；" + "连续 "
                            + pending.size() + " 周未记为\"未找到\"，下次同步会重试");
                }
                pending.forEach(sink);
                done += pending.size();
                pending.clear();
            }
        }
        pending.forEach(sink);
        return done + pending.size();
    }

    public void fetchWeeks(List<LocalDate> weeks, MvSourceClient.SyncProgress progress, Consumer<WeekResult> sink) {
        fetchWeeks(weeks, progress, sink, null);
    }

    static URI uriOf(String fileName) {
        return URI.create(BASE + fileName);
    }

    WeekResult fetchWeek(LocalDate friday) {
        for (String name : candidateFileNames(friday)) {
            byte[] pdf = http.getBytesOrNull(uriOf(name));
            if (pdf == null) continue;
            LocalDate reportDate = dateOf(name);
            String text;
            try {
                text = extractText(pdf);
            } catch (IOException | RuntimeException e) {
                return new WeekResult(
                        friday, "PARSE_FAILED", reportDate, name, null, "PDF 文本提取失败：" + e.getMessage(), Map.of());
            }
            FactsetParse parsed = parseText(text, reportDate);
            if (!parsed.ok()) {
                String message =
                        text.toLowerCase(Locale.ROOT).contains("valuation data") ? NO_VALUATION : "未找到远期 PE 句式";
                return new WeekResult(friday, "PARSE_FAILED", reportDate, name, null, message, Map.of());
            }
            String message = parsed.missing().isEmpty() ? null : "missing: " + String.join(",", parsed.missing());
            return new WeekResult(
                    friday,
                    "PARSED",
                    reportDate,
                    name,
                    parsed.fiscalQuarter(),
                    message,
                    parsed.values(),
                    parsed.missing(),
                    parsed.estimated());
        }
        return new WeekResult(friday, "NOT_FOUND", null, null, null, null, Map.of());
    }

    /** The valuation section (trailing P/E, CY growth, target price) sits around pages 8-12, so the first 30 pages are read. */
    public static String extractText(byte[] pdf) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setStartPage(1);
            stripper.setEndPage(Math.min(MAX_PAGES, Math.max(1, doc.getNumberOfPages())));
            return stripper.getText(doc);
        }
    }

    static String normalize(String text) {
        return text.replace('\uF0B7', ' ')
                .replace('•', ' ')
                .replace('\uFFFD', ' ')
                .replace('’', '\'')
                .replace('\u00A0', ' ')
                .replaceAll("\\s+", " ")
                .trim();
    }

    /**
     * Extracts every figure of design §3.1.4. A report counts as parsed when it has the forward P/E, or (for the few weeks FactSet
     * published without valuation data) at least {@link #MIN_FIELDS_WITHOUT_PE} other figures; {@code missing} lists the rest.
     */
    public static FactsetParse parseText(String rawText, LocalDate reportDate) {
        String text = normalize(rawText);
        Map<String, Double> values = new LinkedHashMap<>();
        Set<String> estimated = new HashSet<>();
        String quarter = null;
        Double targetUpside = null;

        Matcher fwd = FWD_PE.matcher(text);
        while (fwd.find()) {
            double pe = num(fwd.group(1));
            // The averages may only appear in a later repetition of the same figure (2017: bullet without them, section
            // with them).
            if (values.containsKey("FS_FWD_PE") && values.get("FS_FWD_PE") != pe) continue;
            values.put("FS_FWD_PE", pe);
            String after = upToTrailingPe(fwd.group(2));
            putFirstIfAbsent(AVG5, after, "FS_FWD_PE_AVG5Y", values);
            putFirstIfAbsent(AVG10, after, "FS_FWD_PE_AVG10Y", values);
            if (values.containsKey("FS_FWD_PE_AVG5Y") && values.containsKey("FS_FWD_PE_AVG10Y")) break;
        }

        Matcher ttm = TTM_PE.matcher(text);
        if (ttm.find()) values.put("FS_TTM_PE", num(ttm.group(1)));

        Matcher eps = EPS_BLENDED.matcher(text);
        boolean epsFound = eps.find();
        if (!epsFound) {
            eps = EPS_ESTIMATED.matcher(text);
            epsFound = eps.find();
            if (epsFound) estimated.add("FS_EPS_G_Q");
        }
        if (epsFound) {
            quarter = eps.group(1).toUpperCase(Locale.ROOT);
            values.put("FS_EPS_G_Q", signed(eps.group(2), num(eps.group(3))));
        }

        Matcher rev = REV_BLENDED.matcher(text);
        boolean revFound = rev.find();
        if (!revFound) {
            rev = REV_ESTIMATED.matcher(text);
            revFound = rev.find();
            if (revFound) estimated.add("FS_REV_G_Q");
        }
        if (revFound) values.put("FS_REV_G_Q", signed(rev.group(1), num(rev.group(2))));

        Matcher beat = BEAT.matcher(text);
        if (beat.find()) values.put("FS_BEAT_EPS", num(beat.group(1)));

        Matcher ny = NEXT_YEAR.matcher(text);
        while (ny.find()) {
            if (Integer.parseInt(ny.group(1)) == reportDate.getYear() + 1) {
                values.put("FS_EPS_G_NY", num(ny.group(2)));
                values.put("FS_REV_G_NY", num(ny.group(3)));
                break;
            }
        }

        Matcher target = TARGET.matcher(text);
        if (target.find()) {
            values.put("FS_TARGET", num(target.group(1)));
            values.put("FS_CLOSE", num(target.group(4)));
            double pct = num(target.group(2));
            targetUpside = "below".equalsIgnoreCase(target.group(3)) ? -Math.abs(pct) : Math.abs(pct);
        }

        List<String> missing =
                FIELDS.stream().filter(f -> !values.containsKey(f)).toList();
        boolean ok = values.containsKey("FS_FWD_PE") || values.size() >= MIN_FIELDS_WITHOUT_PE;
        if (!ok) return new FactsetParse(false, Map.of(), null, missing, null, Set.of());
        return new FactsetParse(true, values, quarter, missing, targetUpside, Set.copyOf(estimated));
    }

    private static void putFirstIfAbsent(Pattern pattern, String text, String code, Map<String, Double> values) {
        if (values.containsKey(code)) return;
        Matcher m = pattern.matcher(text);
        if (m.find()) values.put(code, num(m.group(1)));
    }

    /** The text after a forward P/E figure, cut where the trailing P/E sentence (with its own averages) begins. */
    private static String upToTrailingPe(String after) {
        int i = after.toLowerCase(Locale.ROOT).indexOf("trailing");
        return i >= 0 ? after.substring(0, i) : after;
    }

    /** "decline" with a positive number means a drop; the real reports already print the minus sign, which must not be negated twice. */
    private static double signed(String wording, double value) {
        return wording.equalsIgnoreCase("decline") && value > 0 ? -value : value;
    }

    private static double num(String s) {
        return Double.parseDouble(s.replace(",", ""));
    }
}
