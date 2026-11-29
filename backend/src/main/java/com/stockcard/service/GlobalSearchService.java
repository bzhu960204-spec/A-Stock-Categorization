package com.stockcard.service;

import com.stockcard.dto.GlobalSearch;
import com.stockcard.dto.GlobalSearch.Group;
import com.stockcard.dto.GlobalSearch.Hit;
import com.stockcard.dto.GlobalSearch.Kind;
import com.stockcard.dto.GlobalSearch.Match;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Global search (Ctrl+K, plan section 8 item 1) over stocks, research reports, ideas, trades and market events. SQL
 * {@code LIKE} only narrows the rows down; each candidate is then checked again on its plain text, so a keyword that only
 * occurs in HTML markup or a Markdown link target (e.g. "div", "api") is not a match and the totals stay accurate.
 */
@Service
public class GlobalSearchService {

    static final int MAX_HITS = 8;
    static final int MAX_QUERY_LENGTH = 100;
    static final int SNIPPET_BEFORE = 20;
    static final int SNIPPET_LENGTH = 70;

    private record Field(String column, String label) {}

    /** Stock profile columns, in the order the profile shows them (notes / recommender first: they are short). */
    private static final List<Field> PROFILE_FIELDS = List.of(
            new Field("notes", "备注"),
            new Field("recommender", "推荐人"),
            new Field("business", "业务"),
            new Field("customers", "客户"),
            new Field("industry_position", "行业地位"),
            new Field("competitors", "竞争对手"),
            new Field("strengths", "竞争优势"),
            new Field("structural_weaknesses", "结构性弱点"),
            new Field("founder_ceo_holding", "创始人CEO及持股"),
            new Field("future", "面向未来"));

    private final JdbcTemplate jdbc;

    public GlobalSearchService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public GlobalSearch.Response search(@Nullable String query) {
        String q = query == null ? "" : query.trim();
        if (q.length() > MAX_QUERY_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "搜索词不能超过 " + MAX_QUERY_LENGTH + " 个字符");
        }
        if (q.isEmpty()) return new GlobalSearch.Response(q, List.of());
        Keyword kw = new Keyword(q);
        List<Group> groups = Stream.of(stocks(kw), reports(kw), ideas(kw), trades(kw), events(kw))
                .filter(g -> g.total() > 0)
                .toList();
        return new GlobalSearch.Response(q, groups);
    }

    // ── Stocks ────────────────────────────────────────────────────────────────

    private record StockRow(String code, String name, boolean archived) {}

    private record StockMatch(
            Match match,
            @Nullable String location,
            @Nullable String snippet) {}

    private Group stocks(Keyword kw) {
        Map<Long, StockRow> stocks = new HashMap<>();
        jdbc.query("SELECT id, code, name, archived FROM stocks", rs -> {
            stocks.put(
                    rs.getLong("id"),
                    new StockRow(rs.getString("code"), rs.getString("name"), rs.getBoolean("archived")));
        });

        Map<Long, StockMatch> best = new HashMap<>();
        List<String> columns = Stream.concat(
                        Stream.of("code", "name"), PROFILE_FIELDS.stream().map(Field::column))
                .toList();
        String where = columns.stream().map(c -> "LOWER(" + c + ") LIKE ?").collect(Collectors.joining(" OR "));
        jdbc.query(
                "SELECT id, " + String.join(", ", columns) + " FROM stocks WHERE " + where,
                rs -> {
                    long id = rs.getLong("id");
                    if (kw.in(rs.getString("code")) || kw.in(rs.getString("name"))) {
                        offer(best, id, new StockMatch(Match.TITLE, null, null));
                        return;
                    }
                    for (Field f : PROFILE_FIELDS) {
                        String text = plainText(rs.getString(f.column()));
                        int at = kw.indexIn(text);
                        if (at >= 0) {
                            offer(best, id, new StockMatch(Match.PROFILE, f.label(), snippet(text, at, kw.length())));
                            return;
                        }
                    }
                },
                kw.patterns(columns.size()));

        stockChildren(
                kw,
                best,
                "SELECT stock_id, title, content, category FROM stock_documents WHERE LOWER(title) LIKE ? "
                        + "OR LOWER(content) LIKE ? OR LOWER(COALESCE(category, '')) LIKE ? ORDER BY updated_at DESC",
                3,
                Match.DOCUMENT,
                "文档");
        stockChildren(
                kw,
                best,
                "SELECT stock_id, title, content, NULL AS category FROM earnings_reports WHERE LOWER(title) LIKE ? "
                        + "OR LOWER(content) LIKE ? ORDER BY updated_at DESC",
                2,
                Match.EARNINGS,
                "财报");
        stockChildren(
                kw,
                best,
                "SELECT stock_id, title, content, NULL AS category FROM industry_chains WHERE LOWER(title) LIKE ? "
                        + "OR LOWER(content) LIKE ? ORDER BY updated_at DESC",
                2,
                Match.INDUSTRY_CHAIN,
                "产业链");

        String q = kw.query();
        Comparator<Map.Entry<Long, StockMatch>> order = Comparator.<Map.Entry<Long, StockMatch>>comparingInt(e -> {
                    StockRow s = stocks.get(e.getKey());
                    return s.code().equalsIgnoreCase(q) || s.name().equalsIgnoreCase(q) ? 0 : 1;
                })
                .thenComparingInt(e -> e.getValue().match().ordinal())
                .thenComparing(e -> stocks.get(e.getKey()).archived())
                .thenComparing(e -> stocks.get(e.getKey()).code());
        List<Hit> hits = best.entrySet().stream()
                .filter(e -> stocks.containsKey(e.getKey()))
                .sorted(order)
                .map(e -> {
                    StockRow s = stocks.get(e.getKey());
                    StockMatch m = e.getValue();
                    return new Hit(
                            e.getKey(), s.name(), s.code(), m.location(), m.snippet(), m.match(), s.archived(), null);
                })
                .toList();
        return group(Kind.STOCK, hits);
    }

    /** Documents, earnings reports and industry chains of a stock: the stock is the hit, the child is its location. */
    private void stockChildren(
            Keyword kw, Map<Long, StockMatch> best, String sql, int params, Match match, String label) {
        jdbc.query(
                sql,
                rs -> {
                    String title = rs.getString("title");
                    String text = plainText(rs.getString("content"));
                    int at = kw.indexIn(text);
                    if (!kw.in(title) && at < 0 && !kw.in(rs.getString("category"))) return;
                    String snippet = at >= 0 ? snippet(text, at, kw.length()) : lead(text);
                    offer(best, rs.getLong("stock_id"), new StockMatch(match, label + "《" + title + "》", snippet));
                },
                kw.patterns(params));
    }

    /** Keeps the most telling match per stock (lowest {@link Match} ordinal; the first one found on a tie). */
    private static void offer(Map<Long, StockMatch> best, long stockId, StockMatch candidate) {
        best.merge(
                stockId,
                candidate,
                (old, next) -> next.match().ordinal() < old.match().ordinal() ? next : old);
    }

    // ── Reports, ideas, trades, events ────────────────────────────────────────

    private record Entry(
            long id,
            String title,
            @Nullable String subtitle,
            @Nullable String body,
            @Nullable String source,
            boolean archived,
            @Nullable LocalDate date,
            LocalDateTime sortTime) {}

    private Group reports(Keyword kw) {
        return entries(
                Kind.REPORT,
                kw,
                "SELECT r.id, r.title, r.content, r.source, r.archived, r.created_at, s.name AS sector "
                        + "FROM sector_reports r JOIN sectors s ON s.id = r.sector_id "
                        + "WHERE LOWER(r.title) LIKE ? OR LOWER(r.content) LIKE ? OR LOWER(COALESCE(r.source, '')) LIKE ?",
                3,
                rs -> {
                    LocalDateTime created = time(rs, "created_at");
                    return new Entry(
                            rs.getLong("id"),
                            rs.getString("title"),
                            rs.getString("sector"),
                            rs.getString("content"),
                            rs.getString("source"),
                            rs.getBoolean("archived"),
                            created.toLocalDate(),
                            created);
                });
    }

    private Group ideas(Keyword kw) {
        return entries(
                Kind.IDEA,
                kw,
                "SELECT i.id, i.title, i.content, i.archived, i.created_at, c.name AS folder FROM ideas i "
                        + "LEFT JOIN idea_categories c ON c.id = i.category_id "
                        + "WHERE LOWER(i.title) LIKE ? OR LOWER(i.content) LIKE ?",
                2,
                rs -> docEntry(rs, rs.getBoolean("archived")));
    }

    private Group trades(Keyword kw) {
        return entries(
                Kind.TRADE,
                kw,
                "SELECT t.id, t.title, t.content, t.created_at, c.name AS folder FROM trades t "
                        + "LEFT JOIN trade_categories c ON c.id = t.category_id "
                        + "WHERE LOWER(t.title) LIKE ? OR LOWER(t.content) LIKE ?",
                2,
                rs -> docEntry(rs, false));
    }

    private static Entry docEntry(ResultSet rs, boolean archived) throws SQLException {
        LocalDateTime created = time(rs, "created_at");
        return new Entry(
                rs.getLong("id"),
                rs.getString("title"),
                rs.getString("folder"),
                rs.getString("content"),
                null,
                archived,
                created.toLocalDate(),
                created);
    }

    private Group events(Keyword kw) {
        return entries(
                Kind.EVENT,
                kw,
                "SELECT id, title, description, event_date, category FROM market_events "
                        + "WHERE LOWER(title) LIKE ? OR LOWER(description) LIKE ?",
                2,
                rs -> {
                    LocalDate date = rs.getObject("event_date", LocalDate.class);
                    return new Entry(
                            rs.getLong("id"),
                            rs.getString("title"),
                            rs.getString("category"),
                            rs.getString("description"),
                            null,
                            false,
                            date,
                            date.atStartOfDay());
                });
    }

    @FunctionalInterface
    private interface EntryMapper {
        Entry map(ResultSet rs) throws SQLException;
    }

    private record Ranked(Entry entry, Hit hit, boolean titleHit) {}

    /** Title matches first, then active before archived, then newest first. */
    private Group entries(Kind kind, Keyword kw, String sql, int params, EntryMapper mapper) {
        List<Ranked> ranked = new ArrayList<>();
        jdbc.query(
                sql,
                rs -> {
                    Entry e = mapper.map(rs);
                    boolean titleHit = kw.in(e.title());
                    String text = plainText(e.body());
                    int at = kw.indexIn(text);
                    boolean sourceHit = kw.in(e.source());
                    if (!titleHit && at < 0 && !sourceHit) return;
                    Match match = titleHit ? Match.TITLE : at >= 0 ? Match.CONTENT : Match.SOURCE;
                    Hit hit = new Hit(
                            e.id(),
                            e.title(),
                            e.subtitle(),
                            match == Match.SOURCE ? "来源：" + e.source() : null,
                            at >= 0 ? snippet(text, at, kw.length()) : lead(text),
                            match,
                            e.archived(),
                            e.date() == null ? null : e.date().toString());
                    ranked.add(new Ranked(e, hit, titleHit));
                },
                kw.patterns(params));
        ranked.sort(Comparator.comparing((Ranked r) -> !r.titleHit())
                .thenComparing(r -> r.entry().archived())
                .thenComparing(r -> r.entry().sortTime(), Comparator.reverseOrder())
                .thenComparing(r -> r.entry().id(), Comparator.reverseOrder()));
        return group(kind, ranked.stream().map(Ranked::hit).toList());
    }

    private static Group group(Kind kind, List<Hit> all) {
        return new Group(kind, all.size(), List.copyOf(all.subList(0, Math.min(MAX_HITS, all.size()))));
    }

    private static LocalDateTime time(ResultSet rs, String column) throws SQLException {
        Timestamp ts = rs.getTimestamp(column);
        return ts == null ? LocalDateTime.MIN : ts.toLocalDateTime();
    }

    // ── Text helpers ──────────────────────────────────────────────────────────

    /** The trimmed query, its SQL LIKE pattern, and a case-insensitive literal matcher for the plain-text check. */
    record Keyword(String query, String pattern, Pattern regex) {
        Keyword(String query) {
            this(
                    query,
                    SearchPatterns.contains(query),
                    Pattern.compile(Pattern.quote(query), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE));
        }

        int length() {
            return query.length();
        }

        int indexIn(@Nullable String text) {
            if (text == null) return -1;
            java.util.regex.Matcher m = regex.matcher(text);
            return m.find() ? m.start() : -1;
        }

        boolean in(@Nullable String text) {
            return indexIn(text) >= 0;
        }

        Object[] patterns(int n) {
            Object[] out = new Object[n];
            Arrays.fill(out, pattern);
            return out;
        }
    }

    private static final Pattern SCRIPT_OR_STYLE = Pattern.compile("(?is)<(script|style)\\b[^>]*>.*?</\\1\\s*>");
    private static final Pattern COMMENT = Pattern.compile("(?s)<!--.*?-->");
    // Only real tags: "PE < 20" or "a<b" in Markdown text is left alone.
    private static final Pattern TAG = Pattern.compile("</?[a-zA-Z][^>]*>");
    private static final Pattern MD_IMAGE = Pattern.compile("!\\[([^\\]]*)\\]\\([^)]*\\)");
    private static final Pattern MD_LINK_TARGET = Pattern.compile("\\]\\([^)]*\\)");
    // Emphasis / code markers and heading hashes: noise in a one-line snippet.
    private static final Pattern MD_MARKERS = Pattern.compile("\\*\\*|__|~~|`+|(?m)^\\s{0,3}#{1,6}\\s+");
    private static final Pattern ENTITY = Pattern.compile("&(#\\d{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z]+);");
    private static final Pattern SPACE = Pattern.compile("\\s+");
    private static final Map<String, String> NAMED_ENTITIES =
            Map.of("nbsp", " ", "lt", "<", "gt", ">", "amp", "&", "quot", "\"", "apos", "'");

    /** Visible text of rich-text HTML or Markdown: tags, image / link targets, emphasis markers and entities removed,
     * whitespace collapsed. */
    static String plainText(@Nullable String content) {
        if (content == null || content.isEmpty()) return "";
        String s = SCRIPT_OR_STYLE.matcher(content).replaceAll(" ");
        s = COMMENT.matcher(s).replaceAll(" ");
        s = TAG.matcher(s).replaceAll(" ");
        s = MD_IMAGE.matcher(s).replaceAll("$1");
        s = MD_LINK_TARGET.matcher(s).replaceAll("]");
        s = MD_MARKERS.matcher(s).replaceAll("");
        s = ENTITY.matcher(s)
                .replaceAll(m -> java.util.regex.Matcher.quoteReplacement(decodeEntity(m.group(1), m.group())));
        return SPACE.matcher(s).replaceAll(" ").trim();
    }

    private static String decodeEntity(String name, String original) {
        if (name.startsWith("#")) {
            try {
                int cp = name.length() > 1 && (name.charAt(1) == 'x' || name.charAt(1) == 'X')
                        ? Integer.parseInt(name.substring(2), 16)
                        : Integer.parseInt(name.substring(1));
                return Character.isValidCodePoint(cp) ? new String(Character.toChars(cp)) : original;
            } catch (NumberFormatException e) {
                return original;
            }
        }
        return NAMED_ENTITIES.getOrDefault(name, original);
    }

    /** About {@link #SNIPPET_LENGTH} characters around the match at {@code index}, with "…" where text was cut. */
    static String snippet(String text, int index, int length) {
        int start = Math.max(0, index - SNIPPET_BEFORE);
        int end = Math.min(text.length(), Math.max(start + SNIPPET_LENGTH, index + length));
        if (start > 0 && Character.isLowSurrogate(text.charAt(start))) start--;
        if (end < text.length() && Character.isLowSurrogate(text.charAt(end))) end++;
        return (start > 0 ? "…" : "") + text.substring(start, end) + (end < text.length() ? "…" : "");
    }

    static @Nullable String lead(String text) {
        return text.isEmpty() ? null : snippet(text, 0, 0);
    }
}
