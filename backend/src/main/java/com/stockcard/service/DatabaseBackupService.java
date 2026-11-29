package com.stockcard.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Online, consistent backups: the database as a SQL script ({@value #SCRIPT_ENTRY}, from one MVCC snapshot) plus the
 * files ({@code app.files.dir}: Idea attachments and editor images) under {@value #FILES_ENTRY}, in one zip. Offline backups made by backup-db.ps1
 * while the app is stopped hold {@code stockdb.mv.db} instead; restore-db.ps1 restores both.
 * Runs automatically when the newest backup is older than the configured interval and keeps the latest N.
 */
@Service
public class DatabaseBackupService {

    private static final Logger log = LoggerFactory.getLogger(DatabaseBackupService.class);
    private static final String PREFIX = "stockdb-";
    private static final String SUFFIX = ".zip";
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    static final String FILES_ENTRY = "files/";
    static final String SCRIPT_ENTRY = "stockdb.sql";
    static final String INFO_ENTRY = "backup-info.properties";

    public record BackupInfo(String fileName, long sizeBytes, Instant createdAt) {}

    private final JdbcTemplate jdbc;
    private final AttachmentStorage files;
    private final Path backupDir;
    private final int keep;
    private final Duration interval;
    private final boolean autoEnabled;
    private final Clock clock;

    @Autowired
    public DatabaseBackupService(
            JdbcTemplate jdbc,
            AttachmentStorage files,
            @Value("${app.backup.dir:./data/backups}") String backupDir,
            @Value("${app.backup.keep:14}") int keep,
            @Value("${app.backup.interval-hours:24}") long intervalHours,
            @Value("${app.backup.enabled:true}") boolean autoEnabled) {
        this(
                jdbc,
                files,
                Paths.get(backupDir),
                keep,
                Duration.ofHours(intervalHours),
                autoEnabled,
                Clock.systemDefaultZone());
    }

    DatabaseBackupService(
            JdbcTemplate jdbc,
            AttachmentStorage files,
            Path backupDir,
            int keep,
            Duration interval,
            boolean autoEnabled,
            Clock clock) {
        this.jdbc = jdbc;
        this.files = files;
        this.backupDir = backupDir.toAbsolutePath().normalize();
        this.keep = Math.max(1, keep);
        this.interval = interval;
        this.autoEnabled = autoEnabled;
        this.clock = clock;
    }

    @Scheduled(
            initialDelayString = "${app.backup.initial-delay-ms:60000}",
            fixedDelayString = "${app.backup.check-interval-ms:3600000}")
    public void backupIfDue() {
        if (!autoEnabled) return;
        try {
            Optional<Instant> latest = listBackups().stream().findFirst().map(BackupInfo::createdAt);
            if (latest.isEmpty() || latest.get().isBefore(clock.instant().minus(interval))) {
                Path file = backupNow();
                log.info("Automatic database backup written to {}", file);
            }
        } catch (RuntimeException e) {
            log.error("Automatic database backup failed", e);
        }
    }

    public synchronized Path backupNow() {
        try {
            Files.createDirectories(backupDir);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create backup directory " + backupDir, e);
        }
        String name = PREFIX + LocalDateTime.now(clock).format(STAMP) + SUFFIX;
        Path target = backupDir.resolve(name);
        // Never listed (no .zip suffix) until it is complete; keeps OneDrive from syncing a half-written backup.
        Path partial = backupDir.resolve(name + ".partial");
        Path script = null;
        try {
            script = Files.createTempFile("stockdb-backup-", ".sql");
            Path sql = script;
            // No attachment file can be deleted in between, so every row in the backup has its file in it.
            files.locked(() -> {
                writeZip(partial, sql, exportSnapshot(sql));
                return null;
            });
            Files.move(partial, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException("Backup " + target + " failed", e);
        } finally {
            deleteQuietly(partial);
            if (script != null) deleteQuietly(script);
        }
        prune();
        return target;
    }

    /**
     * {@code SCRIPT} of the whole database in one SERIALIZABLE (MVCC snapshot) transaction, so all tables are as of one
     * moment and every commit before it is included; writers are not blocked. {@code BACKUP TO} is not used: it copies the
     * live file, and H2 2.x opens such a copy at its last complete chunk set, which can be tens of seconds old (D2b).
     */
    private Properties exportSnapshot(Path sql) {
        return jdbc.execute((ConnectionCallback<Properties>) conn -> {
            boolean autoCommit = conn.getAutoCommit();
            int isolation = conn.getTransactionIsolation();
            conn.setAutoCommit(false);
            conn.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
            try (Statement st = conn.createStatement()) {
                // Path is generated server-side; quotes are still escaped to keep the SQL literal well-formed.
                st.execute("SCRIPT TO '" + sql.toString().replace("'", "''") + "'");
                Properties info = new Properties();
                info.setProperty("format", "script");
                // restore-db.ps1 rebuilds the database with this H2 version, so the file format matches the app's.
                info.setProperty(
                        "h2Version",
                        conn.getMetaData().getDatabaseProductVersion().split(" ")[0]);
                try (ResultSet rs = st.executeQuery("SELECT \"version\" FROM \"flyway_schema_history\" "
                        + "WHERE \"success\" ORDER BY \"installed_rank\" DESC LIMIT 1")) {
                    if (rs.next()) info.setProperty("schemaVersion", rs.getString(1));
                } catch (SQLException noFlywayTable) {
                    // only in tests that back up a bare database
                }
                conn.commit();
                return info;
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setTransactionIsolation(isolation);
                conn.setAutoCommit(autoCommit);
            }
        });
    }

    /** {@value #SCRIPT_ENTRY}, {@value #INFO_ENTRY} and {@code app.files.dir} under {@value #FILES_ENTRY}. */
    private void writeZip(Path zip, Path sql, Properties info) {
        info.setProperty("createdAt", LocalDateTime.now(clock).toString());
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            out.putNextEntry(new ZipEntry(SCRIPT_ENTRY));
            Files.copy(sql, out);
            out.closeEntry();
            out.putNextEntry(new ZipEntry(INFO_ENTRY));
            info.store(out, "Stock Card backup; restore with restore-db.cmd");
            out.closeEntry();
            addFiles(out);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write backup " + zip, e);
        }
    }

    /** Copies {@code app.files.dir} into the zip (temp files of uploads in progress are skipped). */
    private void addFiles(ZipOutputStream out) throws IOException {
        Path root = files.root();
        if (!Files.isDirectory(root)) return;
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path file : (Iterable<Path>) walk.filter(Files::isRegularFile)::iterator) {
                if (file.getFileName().toString().endsWith(AttachmentStorage.TMP_SUFFIX)) continue;
                String relative = root.relativize(file).toString().replace('\\', '/');
                out.putNextEntry(new ZipEntry(FILES_ENTRY + relative));
                Files.copy(file, out);
                out.closeEntry();
            }
        }
    }

    private static void deleteQuietly(Path p) {
        try {
            Files.deleteIfExists(p);
        } catch (IOException e) {
            log.warn("Could not delete temporary backup file {}", p, e);
        }
    }

    /** Newest first. */
    public List<BackupInfo> listBackups() {
        if (!Files.isDirectory(backupDir)) return List.of();
        try (Stream<Path> files = Files.list(backupDir)) {
            return files.filter(p -> {
                        String n = p.getFileName().toString();
                        return n.startsWith(PREFIX) && n.endsWith(SUFFIX);
                    })
                    .sorted(Comparator.comparing((Path p) -> p.getFileName().toString())
                            .reversed())
                    .map(this::toInfo)
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void prune() {
        List<BackupInfo> all = listBackups();
        for (BackupInfo old : all.subList(Math.min(keep, all.size()), all.size())) {
            try {
                Files.deleteIfExists(backupDir.resolve(old.fileName()));
            } catch (IOException e) {
                log.warn("Could not delete old backup {}", old.fileName(), e);
            }
        }
    }

    private BackupInfo toInfo(Path p) {
        try {
            return new BackupInfo(
                    p.getFileName().toString(),
                    Files.size(p),
                    Files.getLastModifiedTime(p).toInstant());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
