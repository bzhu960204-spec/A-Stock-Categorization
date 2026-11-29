package db.migration;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * D3b: moves editor image bytes out of {@code stock_images.data} (BLOB) into files under {@code app.files.dir}/images
 * (Flyway placeholder {@code filesdir}); the row keeps the relative path in {@code storage_path}. Same procedure as V11:
 * every file is written and read back (length + SHA-256) before the schema is touched, so a failure leaves the table
 * and its BLOBs unchanged; file names derive from the row id, so a re-run overwrites. Never edit once released.
 */
public class V12__Move_stock_images_to_files extends BaseJavaMigration {

    private static final Logger log = LoggerFactory.getLogger(V12__Move_stock_images_to_files.class);
    static final String PLACEHOLDER = "filesdir";

    @Override
    public void migrate(Context context) throws Exception {
        Connection conn = context.getConnection();
        record Moved(long id, String path) {}
        List<Moved> moved = new ArrayList<>();
        long bytes = 0;

        try (Statement st = conn.createStatement();
                ResultSet rs = st.executeQuery("SELECT id, data FROM stock_images ORDER BY id")) {
            Path root = null;
            while (rs.next()) {
                if (root == null) root = filesRoot(context);
                long id = rs.getLong(1);
                String relative =
                        "images/" + UUID.nameUUIDFromBytes(("stock-image-" + id).getBytes(StandardCharsets.UTF_8));
                try (InputStream in = rs.getBinaryStream(2)) {
                    bytes += write(root, relative, in);
                }
                moved.add(new Moved(id, relative));
            }
        }

        try (Statement st = conn.createStatement()) {
            // IF NOT EXISTS: a re-run after a failure further down must not trip over the column it already added.
            st.execute("ALTER TABLE stock_images ADD COLUMN IF NOT EXISTS storage_path VARCHAR(500)");
        }
        try (PreparedStatement update =
                conn.prepareStatement("UPDATE stock_images SET storage_path = ? WHERE id = ?")) {
            for (Moved m : moved) {
                update.setString(1, m.path());
                update.setLong(2, m.id());
                update.addBatch();
            }
            update.executeBatch();
        }
        try (Statement st = conn.createStatement()) {
            st.execute("ALTER TABLE stock_images ALTER COLUMN storage_path SET NOT NULL");
            st.execute("ALTER TABLE stock_images DROP COLUMN data");
        }
        if (!moved.isEmpty()) {
            log.info("Moved {} image(s) ({} bytes) from the database to files", moved.size(), bytes);
        }
    }

    private static Path filesRoot(Context context) {
        String dir = context.getConfiguration().getPlaceholders().get(PLACEHOLDER);
        if (dir == null || dir.isBlank()) {
            throw new IllegalStateException(
                    "Flyway placeholder '" + PLACEHOLDER + "' (app.files.dir) is not set; cannot move images");
        }
        return Paths.get(dir).toAbsolutePath().normalize();
    }

    /** Streams the BLOB to a temp file, moves it into place and verifies it by reading it back. */
    private static long write(Path root, String relative, InputStream in) throws Exception {
        Path target = root.resolve(relative);
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.createDirectories(target.getParent());
        MessageDigest written = MessageDigest.getInstance("SHA-256");
        long length;
        try (DigestInputStream digesting = new DigestInputStream(in, written);
                OutputStream out = Files.newOutputStream(tmp)) {
            length = digesting.transferTo(out);
        }
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);

        byte[] expected = written.digest();
        byte[] actual = sha256(target);
        if (Files.size(target) != length || !Arrays.equals(expected, actual)) {
            throw new IOException("Verification failed for " + target + ": expected " + length + " bytes / "
                    + HexFormat.of().formatHex(expected) + ", found " + Files.size(target) + " bytes / "
                    + HexFormat.of().formatHex(actual));
        }
        return length;
    }

    private static byte[] sha256(Path file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new DigestInputStream(Files.newInputStream(file), md)) {
            in.transferTo(OutputStream.nullOutputStream());
        }
        return md.digest();
    }
}
