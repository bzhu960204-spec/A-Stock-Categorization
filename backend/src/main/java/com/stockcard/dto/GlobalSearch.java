package com.stockcard.dto;

import java.util.List;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/** Response of the global search ({@code GET /api/search}, plan section 8 item 1). */
@NullMarked
public final class GlobalSearch {

    private GlobalSearch() {}

    public enum Kind {
        STOCK,
        REPORT,
        IDEA,
        TRADE,
        EVENT
    }

    /** Where the keyword was found; for stocks it decides whether the profile or the document center opens. */
    public enum Match {
        TITLE,
        CONTENT,
        SOURCE,
        PROFILE,
        DOCUMENT,
        EARNINGS,
        INDUSTRY_CHAIN
    }

    /** Non-empty groups in a fixed order (stocks, reports, ideas, trades, events). */
    public record Response(String query, List<Group> groups) {}

    /** {@code total} counts every match; {@code hits} holds the best few. */
    public record Group(Kind kind, int total, List<Hit> hits) {}

    /**
     * One result. {@code subtitle}: stock code, report sector, idea / trade folder or event category; {@code location}:
     * which part matched when it is not the title or body (e.g. a profile section or a document title); {@code date}:
     * ISO date (the event date for events, otherwise the creation date).
     */
    public record Hit(
            long id,
            String title,
            @Nullable String subtitle,
            @Nullable String location,
            @Nullable String snippet,
            Match match,
            boolean archived,
            @Nullable String date) {}
}
