package com.stockcard.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Online, transactionally consistent backups of the H2 file database via {@code BACKUP TO}, with the attachment files
 * ({@code app.files.dir}) added to the same zip under {@value #FILES_ENTRY}.
 * Runs automatically when the newest backup is older than the configured interval and keeps the latest N.
 */
@Service
public class DatabaseBackupService {

    private static final Logger log = LoggerFactory.getLogger(DatabaseBackupService.class);
    private static final String PREFIX = "stockdb-";
    private static final String SUFFIX = ".zip";
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    static final String FILES_ENTRY = "files/";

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
        Path target = backupDir.resolve(PREFIX + LocalDateTime.now(clock).format(STAMP) + SUFFIX);
        // No attachment file can be deleted in between, so every row in the backup has its file in it.
        files.locked(() -> {
            // Path is generated server-side; quotes are still escaped to keep the SQL literal well-formed.
            jdbc.execute("BACKUP TO '" + target.toString().replace("'", "''") + "'");
            try {
                addFiles(target);
            } catch (RuntimeException e) {
                // A zip without the files would look like a complete backup; do not leave it behind.
                try {
                    Files.deleteIfExists(target);
                } catch (IOException suppressed) {
                    e.addSuppressed(suppressed);
                }
                throw e;
            }
            return null;
        });
        prune();
        return target;
    }

    /** Copies {@code app.files.dir} into the zip H2 just wrote (temp files of uploads in progress are skipped). */
    private void addFiles(Path zip) {
        Path root = files.root();
        if (!Files.isDirectory(root)) return;
        try (FileSystem fs = FileSystems.newFileSystem(zip);
                Stream<Path> walk = Files.walk(root)) {
            for (Path file : (Iterable<Path>) walk.filter(Files::isRegularFile)::iterator) {
                if (file.getFileName().toString().endsWith(AttachmentStorage.TMP_SUFFIX)) continue;
                String relative = root.relativize(file).toString().replace('\\', '/');
                Path entry = fs.getPath(FILES_ENTRY + relative);
                Files.createDirectories(entry.getParent());
                Files.copy(file, entry);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot add attachment files to backup " + zip, e);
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
