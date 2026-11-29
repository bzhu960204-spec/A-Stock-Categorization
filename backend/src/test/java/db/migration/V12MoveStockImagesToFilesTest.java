package db.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

class V12MoveStockImagesToFilesTest {

    @TempDir
    Path tmp;

    private static Flyway flyway(String url, String target, Path filesDir) {
        var config = Flyway.configure().dataSource(url, "sa", "").locations("classpath:db/migration");
        if (target != null) config.target(target);
        if (filesDir != null)
            config.placeholders(Map.of(V12__Move_stock_images_to_files.PLACEHOLDER, filesDir.toString()));
        return config.load();
    }

    private static final byte[] PNG = new byte[300];

    static {
        for (int i = 0; i < PNG.length; i++) PNG[i] = (byte) (i * 7);
    }

    private static void seed(String url) throws Exception {
        flyway(url, "11", null).migrate();
        try (Connection c = DriverManager.getConnection(url, "sa", "");
                PreparedStatement insert = c.prepareStatement(
                        "INSERT INTO stock_images (id, content_type, data, created_at) VALUES (?, ?, ?, CURRENT_TIMESTAMP)")) {
            Object[][] rows = {{3L, "image/png", PNG}, {9L, "image/jpeg", new byte[] {(byte) 0xFF, (byte) 0xD8}}};
            for (Object[] r : rows) {
                insert.setLong(1, (Long) r[0]);
                insert.setString(2, (String) r[1]);
                insert.setBytes(3, (byte[]) r[2]);
                insert.executeUpdate();
            }
        }
    }

    @Test
    void movesEveryImageToAFileByteForByteAndDropsTheColumn() throws Exception {
        String url = "jdbc:h2:mem:v12-move;DB_CLOSE_DELAY=-1";
        Path files = tmp.resolve("files");
        seed(url);

        flyway(url, null, files).migrate();

        try (Connection c = DriverManager.getConnection(url, "sa", "");
                Statement st = c.createStatement()) {
            assertThat(columns(st)).contains("STORAGE_PATH", "CONTENT_TYPE").doesNotContain("DATA");
            List<String> paths = new ArrayList<>();
            try (ResultSet rs = st.executeQuery("SELECT storage_path FROM stock_images ORDER BY id")) {
                while (rs.next()) paths.add(rs.getString(1));
            }
            assertThat(paths).hasSize(2).doesNotHaveDuplicates().allMatch(p -> p.startsWith("images/"));
            assertThat(Files.readAllBytes(files.resolve(paths.get(0)))).isEqualTo(PNG);
            assertThat(Files.readAllBytes(files.resolve(paths.get(1)))).containsExactly(0xFF, 0xD8);
            try (Stream<Path> all = Files.walk(files)) {
                assertThat(all.filter(Files::isRegularFile).count())
                        .as("no temp files left")
                        .isEqualTo(2);
            }
            assertThatThrownBy(
                            () -> st.execute(
                                    "INSERT INTO stock_images (content_type, created_at) VALUES ('image/png', CURRENT_TIMESTAMP)"))
                    .as("storage_path is required")
                    .hasMessageContaining("STORAGE_PATH");
        }
    }

    @Test
    void failureLeavesTheTableUntouchedAndCanBeRetriedAfterRepair() throws Exception {
        String url = "jdbc:h2:mem:v12-fail;DB_CLOSE_DELAY=-1";
        seed(url);
        Path notADirectory = Files.writeString(tmp.resolve("files"), "occupied");

        assertThatThrownBy(() -> flyway(url, null, notADirectory).migrate()).isInstanceOf(Exception.class);

        try (Connection c = DriverManager.getConnection(url, "sa", "");
                Statement st = c.createStatement()) {
            assertThat(columns(st)).contains("DATA").doesNotContain("STORAGE_PATH");
            try (ResultSet rs = st.executeQuery("SELECT data FROM stock_images WHERE id = 3")) {
                rs.next();
                assertThat(rs.getBytes(1)).isEqualTo(PNG);
            }
        }

        Flyway fixed = flyway(url, null, tmp.resolve("ok"));
        fixed.repair();
        fixed.migrate();

        try (Connection c = DriverManager.getConnection(url, "sa", "");
                Statement st = c.createStatement();
                ResultSet rs = st.executeQuery("SELECT storage_path FROM stock_images WHERE id = 3")) {
            rs.next();
            assertThat(Files.readAllBytes(tmp.resolve("ok").resolve(rs.getString(1))))
                    .isEqualTo(PNG);
        }
    }

    @Test
    void emptyTableNeedsNoFilesDirectory() throws Exception {
        String url = "jdbc:h2:mem:v12-empty;DB_CLOSE_DELAY=-1";
        flyway(url, null, null).migrate();

        try (Connection c = DriverManager.getConnection(url, "sa", "");
                Statement st = c.createStatement()) {
            assertThat(columns(st)).contains("STORAGE_PATH").doesNotContain("DATA");
        }
    }

    private static List<String> columns(Statement st) throws Exception {
        List<String> names = new ArrayList<>();
        try (ResultSet rs = st.executeQuery(
                "SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = 'STOCK_IMAGES'")) {
            while (rs.next()) names.add(rs.getString(1));
        }
        return names;
    }
}
