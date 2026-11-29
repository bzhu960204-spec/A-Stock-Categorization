package com.stockcard.service.export;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockcard.service.AttachmentStorage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class DataExportServiceTest {

    @TempDir
    Path tmp;

    private JdbcTemplate jdbc;
    private AttachmentStorage files;
    private final ObjectMapper mapper = JsonMapper.builder().build();

    @BeforeEach
    void schema() {
        String url = "jdbc:h2:mem:export-" + System.nanoTime() + ";DB_CLOSE_DELAY=-1";
        Flyway.configure()
                .dataSource(url, "sa", "")
                .locations("classpath:db/migration")
                .placeholders(Map.of("filesdir", tmp.resolve("files").toString()))
                .load()
                .migrate();
        jdbc = new JdbcTemplate(new DriverManagerDataSource(url, "sa", ""));
        files = new AttachmentStorage(tmp.resolve("files").toString());
    }

    /** A new table must be put in FULL, FILTERED or EXCLUDED on purpose, so the export never silently misses data. */
    @Test
    void everyTableIsClassifiedAndEveryClassifiedTableExists() {
        List<String> tables = jdbc.execute((ConnectionCallback<List<String>>) DataExportService::tables);
        Set<String> classified = new HashSet<>(DataExportService.FULL);
        classified.addAll(DataExportService.FILTERED.keySet());
        classified.addAll(DataExportService.EXCLUDED);

        assertThat(tables).as("tables classified in DataExportService").allMatch(classified::contains);
        assertThat(classified).as("classified names that are real tables").allMatch(tables::contains);
    }

    @Test
    void exportsUserDataFilesAndReadableCopyButNotSyncedDataOrApiKeys() throws Exception {
        jdbc.update(
                "INSERT INTO stock_images (id, content_type, storage_path, created_at) VALUES (7, 'image/png', ?, NOW())",
                files.storeImage(new byte[] {1, 2, 3}));
        jdbc.execute("INSERT INTO stocks (id, code, name, archived, business) VALUES "
                + "(1, '600519', '贵州茅台', FALSE, '酱香 ![图](/api/images/7)')");
        jdbc.execute("INSERT INTO stock_documents (stock_id, stock_code, stock_name, title, content, created_at, "
                + "updated_at) VALUES (1, '600519', '贵州茅台', '调研/纪要', '# 要点', NOW(), NOW())");
        jdbc.execute("INSERT INTO idea_categories (id, name, archived) VALUES (3, 'AI', FALSE)");
        jdbc.execute("INSERT INTO ideas (id, title, rating, category_id, content, created_at, updated_at, archived) "
                + "VALUES (5, '算力 <主线>', 4, 3, '<p>见 <img src=\"/api/images/7\"></p>', NOW(), NOW(), FALSE)");
        jdbc.execute("INSERT INTO idea_comments (idea_id, content, created_at, updated_at) "
                + "VALUES (5, '<p>补充</p>', NOW(), NOW())");
        String stored = files.store(5, "附件内容".getBytes(StandardCharsets.UTF_8));
        jdbc.update(
                "INSERT INTO idea_attachments (idea_id, file_name, content_type, file_size, storage_path, "
                        + "created_at) VALUES (5, '研报.pdf', 'application/pdf', 12, ?, NOW())",
                stored);
        jdbc.execute("INSERT INTO trades (title, rating, content, created_at, updated_at) "
                + "VALUES ('买入', 3, '<p>理由</p>', NOW(), NOW())");
        jdbc.execute("INSERT INTO app_settings (setting_key, setting_value) VALUES "
                + "('fred.api-key', 'SECRET-KEY'), ('proxy.enabled', 'true')");
        jdbc.execute(
                "INSERT INTO liquidity_observation (series_code, obs_date, obs_value, source, fetched_at) VALUES "
                        + "('CDS_X', DATE '2026-11-20', 300, 'MANUAL', NOW()), ('SOFR', DATE '2026-11-20', 4.3, 'FRED', NOW())");
        jdbc.execute("INSERT INTO mv_factset_report (week_friday, report_date, status, message, fetched_at) VALUES "
                + "(DATE '2026-11-20', DATE '2026-11-20', 'MANUAL', '远期 PE 22.0 为手动录入', NOW()), "
                + "(DATE '2026-11-13', DATE '2026-11-13', 'PARSED', NULL, NOW())");
        jdbc.execute("INSERT INTO mv_observation (series_code, obs_date, obs_value, source, fetched_at) VALUES "
                + "('FS_FWD_PE', DATE '2026-11-20', 22.0, 'FACTSET', NOW()), "
                + "('FS_FWD_PE', DATE '2026-11-13', 21.5, 'FACTSET', NOW()), "
                + "('M_X', DATE '2026-11-20', 1.5, 'MANUAL', NOW()), "
                + "('SPX', DATE '2026-11-20', 6000, 'YAHOO', NOW())");
        jdbc.execute("INSERT INTO liquidity_fetch_log (source, mode, started_at, status) "
                + "VALUES ('FRED', 'INCREMENTAL', NOW(), 'SUCCESS')");

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataExportService.Summary summary = new DataExportService(jdbc, files, mapper).export(out);
        Map<String, byte[]> zip = unzip(out.toByteArray());

        assertThat(summary.attachmentFiles()).isEqualTo(1);
        assertThat(summary.images()).isEqualTo(1);
        assertThat(zip.get("images/7.png")).containsExactly(1, 2, 3);
        assertThat(new String(zip.get("files/" + stored), StandardCharsets.UTF_8))
                .isEqualTo("附件内容");

        JsonNode manifest = mapper.readTree(zip.get("manifest.json"));
        assertThat(manifest.get("formatVersion").asInt()).isEqualTo(DataExportService.FORMAT_VERSION);
        assertThat(manifest.get("tables").get("ideas").asInt()).isEqualTo(1);

        assertThat(json(zip, "stocks").get(0).get("business").asString()).contains("/api/images/7");
        assertThat(json(zip, "stock_images").get(0).has("data")).isFalse();
        assertThat(json(zip, "stock_images").get(0).get("file").asString()).isEqualTo("images/7.png");
        assertThat(zip.keySet())
                .as("images are exported once, under images/")
                .noneMatch(k -> k.startsWith("files/images/"));
        assertThat(json(zip, "ideas").get(0).get("created_at").asString()).matches("\\d{4}-\\d\\d-\\d\\dT.*");
        assertThat(text(zip, "data/app_settings.json"))
                .contains("proxy.enabled")
                .doesNotContain("SECRET-KEY");
        assertThat(text(zip, "data/liquidity_observation.json"))
                .contains("CDS_X")
                .doesNotContain("SOFR");
        assertThat(json(zip, "mv_observation")
                        .valueStream()
                        .map(n -> n.get("series_code").asString() + "@"
                                + n.get("obs_date").asString())
                        .toList())
                .containsExactlyInAnyOrder("FS_FWD_PE@2026-11-20", "M_X@2026-11-20");
        assertThat(json(zip, "mv_factset_report")
                        .valueStream()
                        .map(n -> n.get("status").asString())
                        .toList())
                .containsExactly("MANUAL");
        assertThat(zip).doesNotContainKeys("data/liquidity_fetch_log.json", "data/flyway_schema_history.json");

        String profile = text(zip, "readable/stocks/600519 贵州茅台 - 档案.md");
        assertThat(profile).contains("## 业务", "../../images/7.png").doesNotContain("/api/images/");
        assertThat(zip).containsKey("readable/stocks/600519 贵州茅台 - 文档 - 调研_纪要 (1).md");
        String idea = text(zip, "readable/ideas/AI - 算力 _主线_ (5).html");
        assertThat(idea).contains("<h1>算力 &lt;主线&gt;</h1>", "../../images/7.png", "../../files/" + stored, "<p>补充</p>");
        assertThat(text(zip, "readable/index.html")).contains("AI / 算力 &lt;主线&gt;", "ideas/AI%20-%20");
        assertThat(zip.keySet()).anyMatch(k -> k.startsWith("readable/trades/"));
    }

    private JsonNode json(Map<String, byte[]> zip, String table) {
        return mapper.readTree(zip.get("data/" + table + ".json"));
    }

    private static String text(Map<String, byte[]> zip, String name) {
        assertThat(zip).containsKey(name);
        return new String(zip.get(name), StandardCharsets.UTF_8);
    }

    private static Map<String, byte[]> unzip(byte[] bytes) throws Exception {
        Map<String, byte[]> out = new HashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) out.put(e.getName(), in.readAllBytes());
        }
        return out;
    }
}
