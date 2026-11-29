package com.stockcard.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.stockcard.dto.GlobalSearch;
import com.stockcard.dto.GlobalSearch.Group;
import com.stockcard.dto.GlobalSearch.Hit;
import com.stockcard.dto.GlobalSearch.Kind;
import com.stockcard.dto.GlobalSearch.Match;
import java.nio.file.Path;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.server.ResponseStatusException;

class GlobalSearchServiceTest {

    @TempDir
    Path tmp;

    private JdbcTemplate jdbc;
    private GlobalSearchService service;

    @BeforeEach
    void schema() {
        String url = "jdbc:h2:mem:search-" + System.nanoTime() + ";DB_CLOSE_DELAY=-1";
        Flyway.configure()
                .dataSource(url, "sa", "")
                .locations("classpath:db/migration")
                .placeholders(Map.of("filesdir", tmp.resolve("files").toString()))
                .load()
                .migrate();
        jdbc = new JdbcTemplate(new DriverManagerDataSource(url, "sa", ""));
        service = new GlobalSearchService(jdbc);
    }

    private Group group(GlobalSearch.Response response, Kind kind) {
        return response.groups().stream()
                .filter(g -> g.kind() == kind)
                .findFirst()
                .orElseThrow();
    }

    private void stock(long id, String code, String name, boolean archived, String business) {
        jdbc.update(
                "INSERT INTO stocks (id, code, name, archived, business) VALUES (?, ?, ?, ?, ?)",
                id,
                code,
                name,
                archived,
                business);
    }

    private void idea(long id, String title, String content, boolean archived, String created) {
        jdbc.update(
                "INSERT INTO ideas (id, title, content, rating, archived, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 0, ?, TIMESTAMP '" + created + " 10:00:00', NOW())",
                id,
                title,
                content,
                archived);
    }

    @Test
    void stocksMatchOnCodeNameProfileAndChildDocumentsWithTheMostTellingLocation() {
        stock(1, "SMIC", "中芯国际", false, "晶圆代工");
        stock(2, "600519", "贵州茅台", false, "白酒，**晶圆**无关");
        stock(3, "002371", "北方华创", true, "设备");
        stock(4, "688981", "晶圆", false, "");
        jdbc.update("INSERT INTO stock_documents (stock_id, stock_code, stock_name, title, content, created_at, "
                + "updated_at) VALUES (3, '002371', '北方华创', '调研纪要', '<p>刻蚀用于晶圆制造</p>', NOW(), NOW())");
        // The name match of stock 1 wins over its own document match.
        jdbc.update("INSERT INTO stock_documents (stock_id, stock_code, stock_name, title, content, created_at, "
                + "updated_at) VALUES (4, '688981', '晶圆', '晶圆文档', 'x', NOW(), NOW())");
        jdbc.update("INSERT INTO industry_chains (stock_id, title, content, created_at, updated_at) "
                + "VALUES (1, '上游', '硅片 晶圆', NOW(), NOW())");

        Group stocks = group(service.search("晶圆"), Kind.STOCK);

        // Exact name first, then profile matches (by code), then documents.
        assertThat(stocks.hits()).extracting(Hit::id).containsExactly(4L, 2L, 1L, 3L);
        Hit exact = stocks.hits().get(0);
        assertThat(exact.match()).isEqualTo(Match.TITLE);
        assertThat(exact.subtitle()).isEqualTo("688981");
        Hit profile = stocks.hits().get(2);
        assertThat(profile.match()).isEqualTo(Match.PROFILE);
        assertThat(profile.location()).isEqualTo("业务");
        assertThat(profile.snippet()).isEqualTo("晶圆代工");
        Hit document = stocks.hits().get(3);
        assertThat(document.match()).isEqualTo(Match.DOCUMENT);
        assertThat(document.location()).isEqualTo("文档《调研纪要》");
        assertThat(document.snippet()).isEqualTo("刻蚀用于晶圆制造");
        assertThat(document.archived()).isTrue();

        Hit code = group(service.search("smic"), Kind.STOCK).hits().get(0);
        assertThat(code.title()).isEqualTo("中芯国际");
        assertThat(code.match()).isEqualTo(Match.TITLE);
    }

    @Test
    void entriesRankTitleThenActiveThenNewestAndSkipMarkupOnlyMatches() {
        idea(1, "旧标题 光模块", "", false, "2026-01-01");
        idea(2, "新标题 光模块", "", true, "2026-06-01");
        idea(3, "正文命中", "<p>关于<strong>光模块</strong>的判断</p>", false, "2026-09-01");
        idea(4, "新标题二 光模块", "", false, "2026-05-01");
        idea(5, "只在属性里", "<p data-note=\"光模块\">无关</p><img src=\"/api/images/1\">", false, "2026-10-01");

        Group ideas = group(service.search("光模块"), Kind.IDEA);
        assertThat(ideas.total()).isEqualTo(4);
        assertThat(ideas.hits()).extracting(Hit::id).containsExactly(4L, 1L, 2L, 3L);
        Hit body = ideas.hits().get(3);
        assertThat(body.match()).isEqualTo(Match.CONTENT);
        assertThat(body.snippet()).isEqualTo("关于 光模块 的判断");
        assertThat(body.date()).isEqualTo("2026-09-01");

        assertThat(service.search("api").groups()).isEmpty();
        assertThat(service.search("strong").groups()).isEmpty();
    }

    @Test
    void reportsTradesAndEventsAreSearchedWithTheirContext() {
        jdbc.update("INSERT INTO sectors (id, name, archived) VALUES (1, '半导体', FALSE)");
        jdbc.update("INSERT INTO sector_reports (id, sector_id, title, content, source, rating, archived, created_at, "
                + "updated_at) VALUES (1, 1, '周报', '<p>无</p>', '中金 HBM 专题', 0, FALSE, NOW(), NOW())");
        jdbc.update("INSERT INTO trade_categories (id, name) VALUES (1, '复盘')");
        jdbc.update("INSERT INTO trades (id, category_id, title, content, rating, created_at, updated_at) "
                + "VALUES (1, 1, '加仓 HBM', '', 0, NOW(), NOW())");
        jdbc.update("INSERT INTO market_events (id, title, description, event_date, category, created_at, updated_at) "
                + "VALUES (1, 'FOMC', '讨论 hbm 供需', DATE '2026-12-10', '央行', NOW(), NOW())");

        GlobalSearch.Response response = service.search("HBM");
        assertThat(response.groups()).extracting(Group::kind).containsExactly(Kind.REPORT, Kind.TRADE, Kind.EVENT);

        Hit report = group(response, Kind.REPORT).hits().get(0);
        assertThat(report.match()).isEqualTo(Match.SOURCE);
        assertThat(report.subtitle()).isEqualTo("半导体");
        assertThat(report.location()).isEqualTo("来源：中金 HBM 专题");
        Hit trade = group(response, Kind.TRADE).hits().get(0);
        assertThat(trade.subtitle()).isEqualTo("复盘");
        assertThat(trade.archived()).isFalse();
        Hit event = group(response, Kind.EVENT).hits().get(0);
        assertThat(event.date()).isEqualTo("2026-12-10");
        assertThat(event.subtitle()).isEqualTo("央行");
        assertThat(event.snippet()).isEqualTo("讨论 hbm 供需");
    }

    @Test
    void totalCountsEveryMatchWhileHitsAreCappedAndWildcardsAreLiteral() {
        for (int i = 1; i <= 10; i++) idea(i, "仓位 " + i, "", false, "2026-01-" + String.format("%02d", i));
        idea(11, "收益 500", "", false, "2026-02-01");
        idea(12, "收益 50%", "", false, "2026-02-02");

        Group ideas = group(service.search("仓位"), Kind.IDEA);
        assertThat(ideas.total()).isEqualTo(10);
        assertThat(ideas.hits()).hasSize(GlobalSearchService.MAX_HITS);
        assertThat(ideas.hits().get(0).id()).isEqualTo(10L);

        assertThat(group(service.search("50%"), Kind.IDEA).hits())
                .extracting(Hit::id)
                .containsExactly(12L);
    }

    @Test
    void blankQueryFindsNothingAndOverlongQueryIsRejected() {
        idea(1, "任何", "", false, "2026-01-01");
        assertThat(service.search("   ").groups()).isEmpty();
        assertThat(service.search(null).query()).isEmpty();
        assertThatThrownBy(() -> service.search("x".repeat(GlobalSearchService.MAX_QUERY_LENGTH + 1)))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("100");
    }

    @Test
    void plainTextKeepsVisibleTextOnly() {
        assertThat(GlobalSearchService.plainText(
                        "<p>A&amp;B&nbsp;&lt;tag&gt; &#20013;&#x6587;</p><!-- note --><script>x()</script>"))
                .isEqualTo("A&B <tag> 中文");
        assertThat(GlobalSearchService.plainText("PE < 20 且 a<b ![图](/api/images/3) [链接](https://x.y)"))
                .isEqualTo("PE < 20 且 a<b 图 [链接]");
        assertThat(GlobalSearchService.plainText("## 要点\n1. **上游芯片**依赖 `MCU`，~~旧~~ a*b"))
                .isEqualTo("要点 1. 上游芯片依赖 MCU，旧 a*b");
    }

    @Test
    void snippetCutsAroundTheMatchWithoutSplittingSurrogatePairs() {
        // The cut 20 chars before the match falls on the second half of an emoji.
        String text = "a" + "😀".repeat(30) + "b关键词" + "尾".repeat(100);
        int at = text.indexOf("关键词");
        assertThat(Character.isLowSurrogate(text.charAt(at - GlobalSearchService.SNIPPET_BEFORE)))
                .isTrue();
        String snippet = GlobalSearchService.snippet(text, at, 3);
        assertThat(snippet).startsWith("…").endsWith("…").contains("关键词");
        String inner = snippet.substring(1, snippet.length() - 1);
        assertThat(inner).startsWith("😀");
        assertThat(inner.codePointCount(0, inner.length())).isLessThanOrEqualTo(GlobalSearchService.SNIPPET_LENGTH);
    }
}
