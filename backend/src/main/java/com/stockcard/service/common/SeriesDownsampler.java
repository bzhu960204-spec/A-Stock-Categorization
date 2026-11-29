package com.stockcard.service.common;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Thins long chart series: a span of more than 10 years keeps the last point of each ISO week, more than 30 years the last
 * point of each month. The span is measured on the points themselves, so a short series inside a long range keeps its detail,
 * and sparser series (weekly, monthly, quarterly) come out unchanged.
 */
public final class SeriesDownsampler {

    static final long WEEKLY_AFTER_YEARS = 10;
    static final long MONTHLY_AFTER_YEARS = 30;

    private SeriesDownsampler() {}

    /** {@code points} must be sorted by date. */
    public static List<SeriesPoint> downsample(List<SeriesPoint> points) {
        if (points.size() < 2) return points;
        LocalDate first = points.get(0).date();
        LocalDate last = points.get(points.size() - 1).date();
        long years = ChronoUnit.YEARS.between(first, last);
        if (years >= MONTHLY_AFTER_YEARS) return lastPerBucket(points, d -> d.getYear() * 100L + d.getMonthValue());
        if (years >= WEEKLY_AFTER_YEARS) {
            return lastPerBucket(
                    points, d -> d.get(IsoFields.WEEK_BASED_YEAR) * 100L + d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
        }
        return points;
    }

    private static List<SeriesPoint> lastPerBucket(List<SeriesPoint> points, Function<LocalDate, Long> bucketOf) {
        List<SeriesPoint> out = new ArrayList<>();
        for (int i = 0; i < points.size(); i++) {
            boolean lastOfBucket = i == points.size() - 1
                    || !bucketOf.apply(points.get(i).date())
                            .equals(bucketOf.apply(points.get(i + 1).date()));
            if (lastOfBucket) out.add(points.get(i));
        }
        return out;
    }
}
