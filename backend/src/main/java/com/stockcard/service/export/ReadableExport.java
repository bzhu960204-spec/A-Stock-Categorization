package com.stockcard.service.export;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipOutputStream;

/**
 * The readable/ part of an export: every note in the format it is stored in, so nothing is converted or lost. Markdown
 * content (stock profile, documents, industry chains, earnings reports) becomes .md; rich text (ideas, trades, research
 * reports) becomes .html. Pasted images point at the export's images/ folder. All files sit two levels deep
 * (readable/&lt;kind&gt;/&lt;file&gt;) so one relative prefix reaches images/ and files/.
 */
final class ReadableExport {

    private static final Pattern IMAGE_URL = Pattern.compile("/api/images/(\\d+)");
    private static final Pattern UNSAFE = Pattern.compile("[\\\\/:*?\"<>|\\p{Cntrl}]+");
    private static final String UP = "../../";

    /** Stock profile columns and their titles, in the order the profile shows them (ProfileModal). */
    private static final String[][] PROFILE = {
        {"business", "业务"},
        {"customers", "客户"},
        {"industry_position", "行业地位"},
        {"competitors", "竞争对手"},
        {"strengths", "竞争优势"},
        {"structural_weaknesses", "结构性弱点"},
        {"founder_ceo_holding", "创始人/CEO持股"},
        {"future", "面向未来"},
        {"strengths_weaknesses", "优势与劣势（旧字段）"},
    };

    private final Connection conn;
    private final ZipOutputStream zip;
    private final Map<Long, String> imageFiles;
    /** Section title → links (label, path relative to readable/). */
    private final Map<String, List<String[]>> index = new LinkedHashMap<>();

    ReadableExport(Connection conn, ZipOutputStream zip, Map<Long, String> imageFiles) {
        this.conn = conn;
        this.zip = zip;
        this.imageFiles = imageFiles;
    }

    void write() throws SQLException, IOException {
        stocks();
        richText(
                "研报",
                "research",
                "SELECT r.id, r.title, s.name AS folder, r.category AS sub, r.rating, r.archived, r.created_at, "
                        + "r.updated_at, r.content, r.source, r.report_date FROM sector_reports r "
                        + "JOIN sectors s ON s.id = r.sector_id ORDER BY s.name, r.created_at DESC");
        richText(
                "Idea",
                "ideas",
                "SELECT i.id, i.title, c.name AS folder, i.sub_category AS sub, i.rating, i.archived, i.created_at, "
                        + "i.updated_at, i.content FROM ideas i LEFT JOIN idea_categories c ON c.id = i.category_id "
                        + "ORDER BY c.name NULLS FIRST, i.created_at DESC");
        richText(
                "交易记录",
                "trades",
                "SELECT t.id, t.title, c.name AS folder, t.sub_category AS sub, t.rating, FALSE AS archived, "
                        + "t.created_at, t.updated_at, t.content FROM trades t "
                        + "LEFT JOIN trade_categories c ON c.id = t.category_id ORDER BY c.name NULLS FIRST, t.created_at DESC");
        writeIndex();
    }

    // ── Stocks (Markdown) ─────────────────────────────────────────────────────

    private void stocks() throws SQLException, IOException {
        List<String[]> links = new ArrayList<>();
        index.put("股票", links);
        try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM stocks ORDER BY archived, code");
                ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                long id = rs.getLong("id");
                String stock = rs.getString("code") + " " + rs.getString("name");
                String prefix = "stocks/" + safe(stock);
                StringBuilder md = new StringBuilder("# ").append(stock).append("\n\n");
                line(md, "市场", rs.getString("market"));
                line(md, "分类", String.join("、", categories(id)));
                Object value = rs.getObject("research_value");
                line(md, "研究价值", value == null ? null : "★".repeat(((Number) value).intValue()));
                line(md, "推荐人", rs.getString("recommender"));
                if (rs.getBoolean("archived")) line(md, "状态", "已归档");
                for (String[] f : PROFILE) section(md, f[1], rs.getString(f[0]));
                section(md, "补充备注", rs.getString("notes"));
                String file = prefix + " - 档案.md";
                put(file, md.toString());
                links.add(new String[] {stock + (rs.getBoolean("archived") ? "（已归档）" : ""), file});
                stockChildren(id, stock, prefix, links);
            }
        }
    }

    private List<String> categories(long stockId) throws SQLException {
        List<String> out = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement("SELECT c.name FROM stock_categories sc "
                + "JOIN categories c ON c.id = sc.category_id WHERE sc.stock_id = ? ORDER BY c.name")) {
            ps.setLong(1, stockId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(rs.getString(1));
            }
        }
        return out;
    }

    private void stockChildren(long stockId, String stock, String prefix, List<String[]> links)
            throws SQLException, IOException {
        String[][] kinds = {
            {"文档", "SELECT id, title, category AS meta, created_at, updated_at, content FROM stock_documents"},
            {"产业链", "SELECT id, title, NULL AS meta, created_at, updated_at, content FROM industry_chains"},
            {
                "财报",
                "SELECT id, title, TRIM(CONCAT_WS(' ', fiscal_period, report_date, result)) AS meta, created_at, "
                        + "updated_at, content FROM earnings_reports"
            },
        };
        for (String[] kind : kinds) {
            try (PreparedStatement ps = conn.prepareStatement(kind[1] + " WHERE stock_id = ? ORDER BY created_at")) {
                ps.setLong(1, stockId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String title = rs.getString("title");
                        StringBuilder md = new StringBuilder("# ").append(title).append("\n\n");
                        line(md, "股票", stock);
                        line(md, kind[0].equals("文档") ? "分类" : "说明", rs.getString("meta"));
                        line(md, "创建", rs.getString("created_at"));
                        line(md, "更新", rs.getString("updated_at"));
                        md.append('\n')
                                .append(images(nullToEmpty(rs.getString("content"))))
                                .append('\n');
                        String file = prefix + " - " + kind[0] + " - " + safe(title) + " (" + rs.getLong("id") + ").md";
                        put(file, md.toString());
                        links.add(new String[] {"　" + kind[0] + "：" + title, file});
                    }
                }
            }
        }
    }

    // ── Ideas / trades / research (HTML) ──────────────────────────────────────

    private void richText(String section, String dir, String sql) throws SQLException, IOException {
        List<String[]> links = new ArrayList<>();
        index.put(section, links);
        try (PreparedStatement ps = conn.prepareStatement(sql);
                ResultSet rs = ps.executeQuery()) {
            boolean research = dir.equals("research");
            while (rs.next()) {
                long id = rs.getLong("id");
                String title = rs.getString("title");
                String folder = rs.getString("folder");
                StringBuilder meta = new StringBuilder();
                meta(meta, research ? "行业" : "文件夹", folder);
                meta(meta, "子分类", rs.getString("sub"));
                int rating = rs.getInt("rating");
                if (rating > 0) meta(meta, "评分", "★".repeat(rating));
                if (research) {
                    meta(meta, "来源", rs.getString("source"));
                    meta(meta, "报告日期", rs.getString("report_date"));
                }
                if (rs.getBoolean("archived")) meta(meta, "状态", "已归档");
                meta(meta, "创建", rs.getString("created_at"));
                meta(meta, "更新", rs.getString("updated_at"));
                StringBuilder body = new StringBuilder(images(nullToEmpty(rs.getString("content"))));
                if (dir.equals("ideas")) ideaExtras(id, body);
                String file =
                        dir + "/" + (folder == null ? "" : safe(folder) + " - ") + safe(title) + " (" + id + ").html";
                put(file, page(title, meta.toString(), body.toString()));
                links.add(new String[] {(folder == null ? "" : folder + " / ") + title, file});
            }
        }
    }

    private void ideaExtras(long ideaId, StringBuilder body) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT file_name, storage_path, file_size FROM idea_attachments WHERE idea_id = ? ORDER BY created_at")) {
            ps.setLong(1, ideaId);
            try (ResultSet rs = ps.executeQuery()) {
                StringBuilder list = new StringBuilder();
                while (rs.next()) {
                    list.append("<li><a href=\"")
                            .append(UP)
                            .append("files/")
                            .append(rs.getString("storage_path"))
                            .append("\" download=\"")
                            .append(escape(rs.getString("file_name")))
                            .append("\">")
                            .append(escape(rs.getString("file_name")))
                            .append("</a>（")
                            .append(rs.getLong("file_size"))
                            .append(" 字节）</li>");
                }
                if (!list.isEmpty()) body.append("<h2>附件</h2><ul>").append(list).append("</ul>");
            }
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT content, created_at FROM idea_comments WHERE idea_id = ? ORDER BY created_at")) {
            ps.setLong(1, ideaId);
            try (ResultSet rs = ps.executeQuery()) {
                StringBuilder list = new StringBuilder();
                while (rs.next()) {
                    list.append("<div class=\"comment\"><div class=\"meta\">")
                            .append(escape(rs.getString("created_at")))
                            .append("</div>")
                            .append(images(rs.getString("content")))
                            .append("</div>");
                }
                if (!list.isEmpty()) body.append("<h2>评论</h2>").append(list);
            }
        }
    }

    // ── Index and helpers ─────────────────────────────────────────────────────

    private void writeIndex() throws IOException {
        StringBuilder body = new StringBuilder();
        for (Map.Entry<String, List<String[]>> e : index.entrySet()) {
            body.append("<h2>")
                    .append(escape(e.getKey()))
                    .append("（")
                    .append(e.getValue().stream()
                            .filter(l -> !l[0].startsWith("　"))
                            .count())
                    .append("）</h2><ul>");
            for (String[] link : e.getValue()) {
                body.append("<li><a href=\"")
                        .append(href(link[1]))
                        .append("\">")
                        .append(escape(link[0]))
                        .append("</a></li>");
            }
            body.append("</ul>");
        }
        String meta = "股票档案与文档为 Markdown（.md，可用任意文本编辑器或笔记软件打开），Idea / 交易 / 研报为 HTML。" + "完整数据见上一级的 data/*.json。";
        zipPut("readable/index.html", page("数据导出", escape(meta), body.toString()));
    }

    private static String href(String path) {
        StringBuilder out = new StringBuilder();
        for (String part : path.split("/")) {
            if (!out.isEmpty()) out.append('/');
            out.append(URLEncoder.encode(part, StandardCharsets.UTF_8).replace("+", "%20"));
        }
        return out.toString();
    }

    private String images(String content) {
        Matcher m = IMAGE_URL.matcher(content);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String file = imageFiles.get(Long.parseLong(m.group(1)));
            m.appendReplacement(out, Matcher.quoteReplacement(file == null ? m.group() : UP + file));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static String page(String title, String meta, String body) {
        return "<!doctype html>\n<html lang=\"zh-CN\"><head><meta charset=\"utf-8\"><title>" + escape(title)
                + "</title><style>body{max-width:860px;margin:2em auto;padding:0 1em;font:16px/1.7 system-ui,sans-serif;"
                + "color:#222}img{max-width:100%}table{border-collapse:collapse}td,th{border:1px solid #ccc;padding:4px 8px}"
                + "pre{background:#f5f5f5;padding:8px;overflow:auto}.meta{color:#777;font-size:14px}"
                + ".comment{border-left:3px solid #ddd;padding-left:12px;margin:12px 0}</style></head><body><h1>"
                + escape(title) + "</h1><div class=\"meta\">" + meta + "</div><hr>" + body + "</body></html>\n";
    }

    private static void meta(StringBuilder meta, String label, String value) {
        if (value == null || value.isBlank()) return;
        if (!meta.isEmpty()) meta.append(" · ");
        meta.append(escape(label)).append("：").append(escape(value));
    }

    private static void line(StringBuilder md, String label, String value) {
        if (value != null && !value.isBlank())
            md.append("- ").append(label).append("：").append(value).append('\n');
    }

    private void section(StringBuilder md, String title, String value) {
        if (value != null && !value.isBlank()) {
            md.append("\n## ")
                    .append(title)
                    .append("\n\n")
                    .append(images(value))
                    .append('\n');
        }
    }

    private void put(String path, String content) throws IOException {
        zipPut("readable/" + path, content);
    }

    private void zipPut(String name, String content) throws IOException {
        DataExportService.put(zip, name, content.getBytes(StandardCharsets.UTF_8));
    }

    static String safe(String name) {
        String s = UNSAFE.matcher(name == null ? "" : name).replaceAll("_").trim();
        if (s.length() > 60) s = s.substring(0, 60).trim();
        return s.isEmpty() ? "_" : s;
    }

    static String escape(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    static String extension(String contentType) {
        if (contentType == null) return ".bin";
        return switch (contentType.toLowerCase().split(";")[0].trim()) {
            case "image/png" -> ".png";
            case "image/jpeg", "image/jpg" -> ".jpg";
            case "image/gif" -> ".gif";
            case "image/webp" -> ".webp";
            case "image/svg+xml" -> ".svg";
            case "image/bmp" -> ".bmp";
            default -> ".bin";
        };
    }
}
