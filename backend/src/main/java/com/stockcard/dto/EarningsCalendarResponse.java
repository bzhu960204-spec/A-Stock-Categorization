package com.stockcard.dto;

import com.stockcard.entity.EarningsCalendarEntry;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.NullMarked;

/**
 * Cached earnings calendar: entries grouped by date ("YYYY-MM-DD", ascending; each day by market cap, descending), the
 * fetch time of each month ("YYYY-MM"), and the entries of the next 7 days.
 */
@NullMarked
public record EarningsCalendarResponse(
        Map<String, List<EarningsCalendarEntry>> calendar,
        Map<String, String> monthsFetched,
        List<EarningsCalendarEntry> watchlist) {}
