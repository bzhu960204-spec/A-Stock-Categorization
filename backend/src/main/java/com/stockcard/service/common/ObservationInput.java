package com.stockcard.service.common;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * Validates hand-entered observations (V-B6): {@code {"date": "2026-11-20", "value": 14.9}} or an array of such objects, at most
 * {@link #MAX_POINTS} of them, dated between {@link #MIN_DATE} and today (US date), with finite values.
 */
public final class ObservationInput {

    public static final LocalDate MIN_DATE = LocalDate.of(1800, 1, 1);
    public static final int MAX_POINTS = 5000;

    private ObservationInput() {}

    public static List<SeriesPoint> parse(JsonNode body, LocalDate today) {
        if (body == null || body.isNull()) throw new IllegalArgumentException("请求体不能为空");
        if (body.isArray() && body.size() > MAX_POINTS)
            throw new IllegalArgumentException("一次最多提交 " + MAX_POINTS + " 条观测值");
        List<SeriesPoint> points = new ArrayList<>();
        if (body.isArray()) {
            for (JsonNode n : body) points.add(toPoint(n, today));
        } else {
            points.add(toPoint(body, today));
        }
        return points;
    }

    private static SeriesPoint toPoint(JsonNode n, LocalDate today) {
        JsonNode date = n.get("date");
        JsonNode value = n.get("value");
        if (date == null || !date.isString()) throw new IllegalArgumentException("date 必须是 YYYY-MM-DD");
        if (value == null || !value.isNumber() || !Double.isFinite(value.doubleValue()))
            throw new IllegalArgumentException("value 必须是数字");
        LocalDate d;
        try {
            d = LocalDate.parse(date.asString());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("date 必须是 YYYY-MM-DD：" + date.asString());
        }
        if (d.isBefore(MIN_DATE) || d.isAfter(today)) {
            throw new IllegalArgumentException("date 必须在 " + MIN_DATE + " 到 " + today + " 之间：" + d);
        }
        return new SeriesPoint(d, value.doubleValue());
    }
}
