package db.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class V11MoveIdeaAttachmentsToFilesTest {

    @TempDir
    Path tmp;

    private static Flyway flyway(String url, String target, Path filesDir) {
        var config = Flyway.configure().dataSource(url, "sa", "").locations("classpath:db/migration");
        if (target != null) config.target(target);
        if (filesDir != null)
            config.placeholders(Map.of(V11__Move_idea_attachments_to_files.PLACEHOLDER, filesDir.toString()));
        return config.load();
    }

    private static final byte[] BINARY = new byte[256];

    static {
        for (int i = 0; i < BINARY.length; i++) BINARY[i] = (byte) i;
    }

    private static void seed(String url) throws Exception {
        flyway(url, "10", null).migrate();
        try (Connection c = DriverManager.getConnection(url, "sa", "");
                Statement st = c.createStatement();
                PreparedStatement insert = c.prepareStatement(
                        "INSERT INTO idea_attachments (id, idea_id, file_name, content_type, file_size, data, created_at) "
                                + "VALUES (?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)")) {
            st.execute(
                    "INSERT INTO ideas (id, title, rating, created_at, updated_at) VALUES "
                            + "(1, 'a', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP), (2, 'b', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
            Object[][] rows = {
                {1L, 1L, "研报 2026.pdf", "application/pdf", BINARY},
                {2L, 1L, "notes.txt", "text/plain", "中文".getBytes(StandardCharsets.UTF_8)},
                {3L, 2L, "empty.bin", "application/octet-stream", new byte[0]},
            };
            for (Object[] r : rows) {
                insert.setLong(1, (Long) r[0]);
                insert.setLong(2, (Long) r[1]);
                insert.setString(3, (String) r[2]);
                insert.setString(4, (String) r[3]);
                insert.setLong(5, ((byte[]) r[4]).length);
                insert.setBytes(6, (byte[]) r[4]);
                insert.executeUpdate();
            }
        }
    }

    @Test
    void movesEveryBlobToAFileByteForByteAndDropsTheColumn() throws Exception {
        String url = "jdbc:h2:mem:v11-move;DB_CLOSE_DELAY=-1";
        Path files = tmp.resolve("files");
        seed(url);

        flyway(url, null, files).migrate();

        try (Connection c = DriverManager.getConnection(url, "sa", "");
                Statement st = c.createStatement()) {
            assertThat(columns(st)).contains("STORAGE_PATH").doesNotContain("DATA");
            List<String> paths = new ArrayList<>();
            try (ResultSet rs = st.executeQuery("SELECT id, idea_id, storage_path FROM idea_attachments ORDER BY id")) {
                while (rs.next()) {
                    assertThat(rs.getString(3)).startsWith("idea-attachments/" + rs.getLong(2) + "/");
                    paths.add(rs.getString(3));
                }
            }
            assertThat(paths).hasSize(3).doesNotHaveDuplicates();
            assertThat(Files.readAllBytes(files.resolve(paths.get(0)))).isEqualTo(BINARY);
            assertThat(Files.readString(files.resolve(paths.get(1)), StandardCharsets.UTF_8))
                    .isEqualTo("中文");
            assertThat(files.resolve(paths.get(2))).isEmptyFile();
            try (Stream<Path> all = Files.walk(files)) {
                assertThat(all.filter(Files::isRegularFile).count())
                        .as("no temp files left")
                        .isEqualTo(3);
            }
            assertThatThrownBy(() -> st.execute(
                            "INSERT INTO idea_attachments (idea_id, file_name, content_type, file_size, created_at) "
                                    + "VALUES (1, 'x', 'text/plain', 0, CURRENT_TIMESTAMP)"))
                    .as("storage_path is required")
                    .hasMessageContaining("STORAGE_PATH");
        }
    }

    @Test
    void failureLeavesTheTableUntouchedAndCanBeRetriedAfterRepair() throws Exception {
        String url = "jdbc:h2:mem:v11-fail;DB_CLOSE_DELAY=-1";
        seed(url);
        Path notADirectory = Files.writeString(tmp.resolve("files"), "occupied");

        assertThatThrownBy(() -> flyway(url, null, notADirectory).migrate()).isInstanceOf(Exception.class);

        try (Connection c = DriverManager.getConnection(url, "sa", "");
                Statement st = c.createStatement()) {
            assertThat(columns(st)).contains("DATA").doesNotContain("STORAGE_PATH");
            try (ResultSet rs = st.executeQuery("SELECT data FROM idea_attachments WHERE id = 1")) {
                rs.next();
                assertThat(rs.getBytes(1)).isEqualTo(BINARY);
            }
        }
        assertThatThrownBy(() -> flyway(url, null, tmp.resolve("ok")).migrate())
                .as("H2 DDL is not transactional, so Flyway keeps the failed V11 until it is repaired")
                .hasMessageContaining("failed");

        Flyway fixed = flyway(url, null, tmp.resolve("ok"));
        fixed.repair();
        fixed.migrate();

        try (Connection c = DriverManager.getConnection(url, "sa", "");
                Statement st = c.createStatement();
                ResultSet rs = st.executeQuery("SELECT storage_path FROM idea_attachments WHERE id = 1")) {
            rs.next();
            assertThat(Files.readAllBytes(tmp.resolve("ok").resolve(rs.getString(1))))
                    .isEqualTo(BINARY);
        }
    }

    @Test
    void emptyTableNeedsNoFilesDirectory() throws Exception {
        String url = "jdbc:h2:mem:v11-empty;DB_CLOSE_DELAY=-1";
        flyway(url, null, null).migrate();

        try (Connection c = DriverManager.getConnection(url, "sa", "");
                Statement st = c.createStatement()) {
            assertThat(columns(st)).contains("STORAGE_PATH").doesNotContain("DATA");
        }
    }

    private static List<String> columns(Statement st) throws Exception {
        List<String> names = new ArrayList<>();
        try (ResultSet rs = st.executeQuery(
                "SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS " + "WHERE TABLE_NAME = 'IDEA_ATTACHMENTS'")) {
            while (rs.next()) names.add(rs.getString(1));
        }
        return names;
    }
}
