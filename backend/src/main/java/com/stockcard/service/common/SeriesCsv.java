package com.stockcard.service.common;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Series as a wide CSV (one date column, one column per series), for the "导出 CSV" buttons of both macro modules. */
public final class SeriesCsv {

    /** {@code header} is the column title, e.g. "席勒 CAPE [SPX_CAPE]". */
    public record Column(String header, List<SeriesPoint> points) {}

    private static final int DECIMALS = 6;

    private SeriesCsv() {}

    /** One row per date any column has a value on, oldest first; missing values are empty. Lines end in CRLF. */
    public static String write(List<Column> columns) {
        TreeSet<LocalDate> dates = new TreeSet<>();
        List<Map<LocalDate, Double>> byDate = new ArrayList<>();
        for (Column c : columns) {
            Map<LocalDate, Double> m = new HashMap<>();
            for (SeriesPoint p : c.points()) {
                m.put(p.date(), p.value());
                dates.add(p.date());
            }
            byDate.add(m);
        }
        StringBuilder out = new StringBuilder("date");
        for (Column c : columns) out.append(',').append(escape(c.header()));
        out.append("\r\n");
        for (LocalDate d : dates) {
            out.append(d);
            for (Map<LocalDate, Double> m : byDate) {
                out.append(',');
                Double v = m.get(d);
                if (v != null && Double.isFinite(v)) out.append(number(v));
            }
            out.append("\r\n");
        }
        return out.toString();
    }

    /** At most six decimals, without trailing zeros or exponent notation. */
    static String number(double v) {
        return BigDecimal.valueOf(v)
                .setScale(DECIMALS, RoundingMode.HALF_UP)
                .stripTrailingZeros()
                .toPlainString();
    }

    static String escape(String text) {
        if (text == null) return "";
        return text.matches("(?s).*[\",\r\n].*") ? '"' + text.replace("\"", "\"\"") + '"' : text;
    }

    /** A download with a UTF-8 BOM, so Excel reads the Chinese headers correctly. */
    public static ResponseEntity<byte[]> download(String csv, String fileName) {
        byte[] body = ("\uFEFF" + csv).getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment()
                                .filename(fileName, StandardCharsets.UTF_8)
                                .build()
                                .toString())
                .body(body);
    }
}
