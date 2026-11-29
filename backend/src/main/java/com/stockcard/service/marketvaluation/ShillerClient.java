package com.stockcard.service.marketvaluation;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Robert Shiller's monthly S&P data ({@code ie_data.xls}), used as the backup for multpl's CAPE / PE / dividend yield / EPS tables.
 * The download link carries a version token, so it is discovered from the landing page on every run.
 */
@Component
public class ShillerClient implements MvSourceClient {

    private static final Pattern XLS_LINK =
            Pattern.compile("href=\"([^\"]*ie_data\\.xls[^\"]*)\"", Pattern.CASE_INSENSITIVE);
    /** Fewer rows than this means the sheet layout changed (the file has ~1,850 monthly rows since 1871). */
    static final int MIN_ROWS = 1000;

    private final MvHttp http;
    private final String landingPage;

    public ShillerClient(
            MvHttp http, @Value("${app.market-valuation.shiller-url:https://shillerdata.com/}") String landingPage) {
        this.http = http;
        this.landingPage = landingPage;
    }

    @Override
    public MvSource source() {
        return MvSource.SHILLER;
    }

    /** The file always holds the full history, so {@code from} / {@code mode} do not matter (upserts are idempotent); {@code to} is today's US date. */
    @Override
    public Map<String, List<MvPoint>> fetch(LocalDate from, LocalDate to, FetchMode mode) {
        URI file = findDataLink(http.getText(URI.create(landingPage)), URI.create(landingPage));
        return parse(http.getBytes(file), to);
    }

    /** The absolute URI of {@code ie_data.xls} linked from the landing page. */
    static URI findDataLink(String html, URI base) {
        Matcher m = XLS_LINK.matcher(html);
        if (!m.find()) throw new IllegalStateException("页面结构可能已变化：未找到 ie_data.xls 下载链接");
        String href = m.group(1).replace("&amp;", "&").replace(" ", "%20");
        if (href.startsWith("//")) href = base.getScheme() + ":" + href;
        return base.resolve(href);
    }

    /**
     * Reads the "Data" sheet: columns are located by their header (Date, P, D, E, CAPE) rather than by position. CAPE / PE are dated
     * the first of the month and the yield / EPS the month end, matching multpl's conventions so the series line up.
     */
    static Map<String, List<MvPoint>> parse(byte[] xls, LocalDate today) {
        try (Workbook wb = new HSSFWorkbook(new ByteArrayInputStream(xls))) {
            Sheet sheet = wb.getSheet("Data");
            if (sheet == null) throw new IllegalStateException("ie_data.xls 中没有 Data 工作表");
            Map<String, Integer> cols = headerColumns(sheet);
            List<MvPoint> cape = new ArrayList<>();
            List<MvPoint> pe = new ArrayList<>();
            List<MvPoint> dy = new ArrayList<>();
            List<MvPoint> eps = new ArrayList<>();
            int headerRow = cols.get("_ROW");
            for (int r = headerRow + 1; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                if (row == null) continue;
                YearMonth ym = month(number(row.getCell(cols.get("DATE"))));
                if (ym == null) continue;
                LocalDate first = ym.atDay(1);
                LocalDate end = ym.atEndOfMonth();
                if (first.isAfter(today)) continue;
                Double p = number(row.getCell(cols.get("P")));
                Double d = number(row.getCell(cols.get("D")));
                Double e = number(row.getCell(cols.get("E")));
                Double c = number(row.getCell(cols.get("CAPE")));
                if (c != null && c >= 3 && c <= 100) cape.add(new MvPoint(first, c, false));
                if (p != null && p > 0 && e != null && e > 0 && p / e <= 200) pe.add(new MvPoint(first, p / e, false));
                if (p != null && p > 0 && d != null && d > 0 && d / p * 100 <= 20)
                    dy.add(new MvPoint(end.isAfter(today) ? today : end, d / p * 100, false));
                if (e != null && e > 0) eps.add(new MvPoint(end.isAfter(today) ? today : end, e, false));
            }
            if (cape.size() < MIN_ROWS)
                throw new IllegalStateException("ie_data.xls 有效行数过少（" + cape.size() + "），表结构可能已变化");
            Map<String, List<MvPoint>> out = new LinkedHashMap<>();
            out.put("SH_CAPE", cape);
            out.put("SH_PE", pe);
            out.put("SH_DY", dy);
            out.put("SH_EPS", eps);
            return out;
        } catch (IOException e) {
            throw new IllegalStateException("无法读取 ie_data.xls：" + e.getMessage(), e);
        }
    }

    /** Finds the header row (first cell "Date") and the columns of P, D, E and CAPE; "_ROW" holds the header row index. */
    private static Map<String, Integer> headerColumns(Sheet sheet) {
        for (int r = 0; r <= Math.min(sheet.getLastRowNum(), 30); r++) {
            Row row = sheet.getRow(r);
            if (row == null || !"DATE".equals(text(row.getCell(0)))) continue;
            Map<String, Integer> cols = new HashMap<>();
            cols.put("_ROW", r);
            cols.put("DATE", 0);
            for (int c = 1; c < row.getLastCellNum(); c++) {
                String h = text(row.getCell(c));
                if (h.isEmpty()) continue;
                cols.putIfAbsent(h, c);
            }
            if (cols.containsKey("P") && cols.containsKey("D") && cols.containsKey("E") && cols.containsKey("CAPE"))
                return cols;
            throw new IllegalStateException("ie_data.xls 表头缺少 P / D / E / CAPE 列");
        }
        throw new IllegalStateException("ie_data.xls 中未找到表头行");
    }

    /** Shiller writes months as a decimal year: 1871.01 = January, 2026.1 = October. */
    static YearMonth month(Double decimal) {
        if (decimal == null || decimal < 1800 || decimal > 2999) return null;
        int year = (int) Math.floor(decimal);
        int month = (int) Math.round((decimal - year) * 100);
        if (month < 1 || month > 12) return null;
        return YearMonth.of(year, month);
    }

    private static Double number(Cell cell) {
        if (cell == null) return null;
        CellType type = cell.getCellType() == CellType.FORMULA ? cell.getCachedFormulaResultType() : cell.getCellType();
        if (type != CellType.NUMERIC) return null;
        double v = cell.getNumericCellValue();
        return Double.isFinite(v) ? v : null;
    }

    private static String text(Cell cell) {
        if (cell == null || cell.getCellType() != CellType.STRING) return "";
        return cell.getStringCellValue().trim().toUpperCase(Locale.ROOT);
    }
}
