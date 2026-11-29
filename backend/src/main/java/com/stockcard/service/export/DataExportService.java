package com.stockcard.service.export;

import com.stockcard.service.AttachmentStorage;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/**
 * "Export all data" (plan section 8): everything the user entered, as plain JSON per table plus the attachment and image
 * files and a readable copy, so it can be read or moved without this app or this H2 version. Synced market data is left
 * out (it can be fetched again), and so are API keys. Not a replacement for the backups (DatabaseBackupService).
 *
 * <p>Read in one SERIALIZABLE (MVCC snapshot) transaction while attachment files cannot be deleted, like the backups.
 */
@Service
public class DataExportService {

    private static final Logger log = LoggerFactory.getLogger(DataExportService.class);
    static final int FORMAT_VERSION = 1;
    static final String MANUAL_FACTSET = "status = 'MANUAL' OR message LIKE '%手动录入%'";

    /**
     * Tables of which only the rows the user entered are exported; the rest is synced and can be fetched again. A manually
     * entered FactSet forward PE is stored as a FACTSET observation and is found through its MANUAL week.
     */
    static final Map<String, String> FILTERED = Map.of(
            "liquidity_observation",
            "source = 'MANUAL'",
            "mv_observation",
            "source = 'MANUAL' OR (series_code = 'FS_FWD_PE' AND obs_date IN "
                    + "(SELECT report_date FROM mv_factset_report WHERE " + MANUAL_FACTSET + "))",
            "mv_factset_report",
            MANUAL_FACTSET,
            // API keys stay out of the export; proxy settings are not secret.
            "app_settings",
            "setting_key LIKE 'proxy.%'");

    /** Synced from external sources, derived, or bookkeeping: not exported. */
    static final Set<String> EXCLUDED = Set.of(
            "earnings_calendar_entries",
            "earnings_month_fetches",
            "fed_text_event",
            "liquidity_fetch_log",
            "mv_fetch_log",
            "qe_radar_state",
            "qe_radar_alert",
            "mv_alert",
            "flyway_schema_history");

    /** Exported in full. Any other table is exported in full too (and logged), so nothing new is silently lost. */
    static final Set<String> FULL = Set.of(
            "categories",
            "stocks",
            "stock_categories",
            "stock_documents",
            "industry_chains",
            "earnings_reports",
            "stock_timeline",
            "stock_images",
            "sectors",
            "sector_reports",
            "idea_categories",
            "ideas",
            "idea_comments",
            "idea_attachments",
            "trade_categories",
            "trades",
            "market_events",
            "tech_cycles",
            "tech_cycle_phases",
            "valuation_snapshots",
            "earnings_notes",
            "liquidity_manual_series",
            "liquidity_threshold",
            "liquidity_weekly_report",
            "mv_manual_series",
            "mv_alert_rule");

    private final JdbcTemplate jdbc;
    private final AttachmentStorage files;
    private final ObjectMapper mapper;

    public DataExportService(JdbcTemplate jdbc, AttachmentStorage files, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.files = files;
        this.mapper = mapper;
    }

    /** Rows per exported table, and how many attachment / image files were written. */
    public record Summary(Map<String, Integer> rows, int attachmentFiles, int images) {}

    /** Writes the whole export as a zip to {@code out} (left open). */
    public Summary export(OutputStream out) {
        return files.locked(() -> jdbc.execute((ConnectionCallback<Summary>) conn -> {
            boolean autoCommit = conn.getAutoCommit();
            int isolation = conn.getTransactionIsolation();
            conn.setAutoCommit(false);
            conn.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
            try {
                ZipOutputStream zip = new ZipOutputStream(new NonClosing(out), StandardCharsets.UTF_8);
                Summary summary = write(conn, zip);
                zip.finish();
                zip.flush();
                return summary;
            } catch (IOException e) {
                throw new UncheckedIOException("Export failed", e);
            } finally {
                conn.rollback();
                conn.setTransactionIsolation(isolation);
                conn.setAutoCommit(autoCommit);
            }
        }));
    }

    private Summary write(Connection conn, ZipOutputStream zip) throws SQLException, IOException {
        Map<String, Integer> counts = new TreeMap<>();
        Map<Long, String> imageFiles = new LinkedHashMap<>();
        int attachments = 0;
        for (String table : tables(conn)) {
            if (EXCLUDED.contains(table)) continue;
            if (!FULL.contains(table) && !FILTERED.containsKey(table)) {
                log.warn("Table {} is not classified in DataExportService; exporting all of its rows", table);
            }
            String where = FILTERED.get(table);
            List<Map<String, Object>> rows =
                    rows(conn, "SELECT * FROM " + table + (where == null ? "" : " WHERE " + where), table);
            counts.put(table, rows.size());
            if (table.equals("idea_attachments")) {
                for (Map<String, Object> row : rows) {
                    String path = (String) row.get("storage_path");
                    Optional<byte[]> bytes = files.read(path);
                    if (bytes.isPresent()) {
                        put(zip, "files/" + path, bytes.get());
                        attachments++;
                    } else {
                        log.warn("Attachment {} has no file at {}; exported without it", row.get("id"), path);
                    }
                }
            }
            if (table.equals("stock_images")) {
                for (Map<String, Object> row : rows) {
                    long id = ((Number) row.get("id")).longValue();
                    String path = (String) row.get("storage_path");
                    Optional<byte[]> bytes = files.read(path);
                    if (bytes.isPresent()) {
                        String name = "images/" + id + ReadableExport.extension((String) row.get("content_type"));
                        put(zip, name, bytes.get());
                        imageFiles.put(id, name);
                        row.put("file", name);
                    } else {
                        log.warn("Image {} has no file at {}; exported without it", id, path);
                    }
                }
            }
            // Written after the file loops so stock_images rows carry their images/ name.
            put(zip, "data/" + table + ".json", json(rows));
        }
        new ReadableExport(conn, zip, imageFiles).write();
        Summary summary = new Summary(counts, attachments, imageFiles.size());
        put(zip, "manifest.json", json(manifest(conn, summary)));
        return summary;
    }

    private byte[] json(Object value) {
        return mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(value);
    }

    private static Map<String, Object> manifest(Connection conn, Summary summary) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("app", "stock-card");
        m.put("formatVersion", FORMAT_VERSION);
        m.put("exportedAt", LocalDateTime.now().toString());
        m.put("schemaVersion", schemaVersion(conn));
        m.put("tables", summary.rows());
        m.put("attachmentFiles", summary.attachmentFiles());
        m.put("images", summary.images());
        m.put("excludedTables", new TreeSet<>(EXCLUDED));
        Map<String, String> filtered = new LinkedHashMap<>();
        filtered.put("liquidity_observation", "仅手动序列的观测值");
        filtered.put("mv_observation", "仅手动序列的观测值与手动录入的 FactSet 远期 PE");
        filtered.put("mv_factset_report", "仅手动录入的周");
        filtered.put("app_settings", "仅代理设置（不含 API Key）");
        m.put("filteredTables", filtered);
        Map<String, String> layout = new LinkedHashMap<>();
        layout.put("data/<table>.json", "每张表一个文件，每行一个对象，键为数据库列名；表之间通过 id 关联");
        layout.put("files/", "Idea 附件，路径即 idea_attachments.storage_path");
        layout.put("images/", "编辑器中粘贴的图片，文件名为 stock_images.id；正文中以 /api/images/<id> 引用");
        layout.put("readable/", "便于阅读的副本：Markdown 内容为 .md，富文本为 .html，入口 readable/index.html");
        m.put("layout", layout);
        return m;
    }

    private static String schemaVersion(Connection conn) {
        try (Statement st = conn.createStatement();
                ResultSet rs = st.executeQuery("SELECT \"version\" FROM \"flyway_schema_history\" "
                        + "WHERE \"success\" ORDER BY \"installed_rank\" DESC LIMIT 1")) {
            return rs.next() ? rs.getString(1) : null;
        } catch (SQLException e) {
            return null;
        }
    }

    static List<String> tables(Connection conn) throws SQLException {
        List<String> out = new ArrayList<>();
        try (Statement st = conn.createStatement();
                ResultSet rs = st.executeQuery("SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES "
                        + "WHERE TABLE_SCHEMA = 'PUBLIC' AND TABLE_TYPE = 'BASE TABLE' ORDER BY TABLE_NAME")) {
            while (rs.next()) out.add(rs.getString(1).toLowerCase(Locale.ROOT));
        }
        return out;
    }

    /** Rows as column → JSON-friendly value. */
    private static List<Map<String, Object>> rows(Connection conn, String sql, String table) throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        try (Statement st = conn.createStatement();
                ResultSet rs = st.executeQuery(sql)) {
            ResultSetMetaData md = rs.getMetaData();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                for (int i = 1; i <= md.getColumnCount(); i++) {
                    String column = md.getColumnLabel(i).toLowerCase(Locale.ROOT);
                    int type = md.getColumnType(i);
                    if (type == Types.BLOB || type == Types.VARBINARY || type == Types.BINARY) {
                        // Binary content lives in app.files.dir (D3 / D3b); a new BLOB column needs an export rule.
                        throw new IllegalStateException("No export rule for binary column " + table + "." + column);
                    }
                    row.put(column, value(rs, i, type));
                }
                out.add(row);
            }
        }
        return out;
    }

    private static Object value(ResultSet rs, int i, int type) throws SQLException {
        Object v = switch (type) {
            case Types.DATE -> rs.getObject(i, LocalDate.class);
            case Types.TIMESTAMP -> rs.getObject(i, LocalDateTime.class);
            case Types.TIMESTAMP_WITH_TIMEZONE -> rs.getObject(i, OffsetDateTime.class);
            case Types.TIME -> rs.getObject(i, LocalTime.class);
            case Types.CLOB, Types.NCLOB -> rs.getString(i);
            default -> rs.getObject(i);
        };
        // ISO strings, independent of the JSON mapper's date settings.
        return v instanceof LocalDate
                        || v instanceof LocalDateTime
                        || v instanceof OffsetDateTime
                        || v instanceof LocalTime
                ? v.toString()
                : v;
    }

    static void put(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes);
        zip.closeEntry();
    }

    /** The servlet stream is closed by the container, not by the zip. */
    private static final class NonClosing extends FilterOutputStream {
        NonClosing(OutputStream out) {
            super(out);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            out.write(b, off, len);
        }

        @Override
        public void close() throws IOException {
            flush();
        }
    }
}
