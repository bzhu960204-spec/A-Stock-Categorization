package com.stockcard.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class DatabaseBackupServiceTest {

    @TempDir
    Path tmp;

    private JdbcTemplate fileDb() {
        DriverManagerDataSource ds = new DriverManagerDataSource(
                "jdbc:h2:file:" + tmp.resolve("db/stockdb").toAbsolutePath() + ";DB_CLOSE_DELAY=-1", "sa", "");
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        jdbc.execute("CREATE TABLE IF NOT EXISTS t(id INT)");
        jdbc.execute("INSERT INTO t VALUES (1)");
        return jdbc;
    }

    private AttachmentStorage files() {
        return new AttachmentStorage(tmp.resolve("files"));
    }

    /** A clock that advances one second per call so every backup gets a distinct file name. */
    private static Clock tickingClock() {
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        return new Clock() {
            private int ticks;

            @Override
            public ZoneId getZone() {
                return ZoneId.of("UTC");
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return start.plusSeconds(ticks++);
            }
        };
    }

    @Test
    void backupIsAScriptThatRestoresTheDatabase() throws Exception {
        JdbcTemplate db = fileDb();
        db.execute("INSERT INTO t VALUES (2)");
        DatabaseBackupService service = new DatabaseBackupService(
                db, files(), tmp.resolve("backups"), 5, Duration.ofHours(24), true, tickingClock());

        Path zip = service.backupNow();

        assertThat(zip).exists();
        Properties info = new Properties();
        try (ZipFile zf = new ZipFile(zip.toFile())) {
            assertThat(zf.stream().map(ZipEntry::getName))
                    .containsExactly(DatabaseBackupService.SCRIPT_ENTRY, DatabaseBackupService.INFO_ENTRY);
            try (var in = zf.getInputStream(zf.getEntry(DatabaseBackupService.INFO_ENTRY))) {
                info.load(in);
            }
        }
        assertThat(info.getProperty("format")).isEqualTo("script");
        assertThat(info.getProperty("h2Version")).matches("\\d+\\.\\d+\\.\\d+");
        assertThat(restore(zip).queryForList("SELECT id FROM t ORDER BY id", Integer.class))
                .containsExactly(1, 2);
        assertThat(service.listBackups()).hasSize(1);
        try (var left = Files.list(tmp.resolve("backups"))) {
            assertThat(left).as("no partial zip left behind").hasSize(1);
        }
    }

    /** All tables come from one moment even while another connection keeps committing to two of them together. */
    @Test
    void backupIsOneConsistentSnapshotWhileWritersKeepCommitting() throws Exception {
        JdbcTemplate db = fileDb();
        db.execute("CREATE TABLE a(id INT PRIMARY KEY); CREATE TABLE b(id INT PRIMARY KEY)");
        DatabaseBackupService service = new DatabaseBackupService(
                db, files(), tmp.resolve("backups"), 10, Duration.ofHours(24), true, tickingClock());
        AtomicBoolean stop = new AtomicBoolean();
        AtomicInteger committed = new AtomicInteger();
        Thread writer = new Thread(() -> {
            try (Connection c = db.getDataSource().getConnection()) {
                c.setAutoCommit(false);
                for (int i = 1; !stop.get(); i++) {
                    c.createStatement().execute("INSERT INTO a VALUES (" + i + ")");
                    c.createStatement().execute("INSERT INTO b VALUES (" + i + ")");
                    c.commit();
                    committed.set(i);
                }
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        writer.start();
        try {
            for (int run = 0; run < 3; run++) {
                Thread.sleep(100);
                int before = committed.get();
                JdbcTemplate restored = restore(service.backupNow());
                Integer a = restored.queryForObject("SELECT COUNT(*) FROM a", Integer.class);
                assertThat(restored.queryForObject("SELECT COUNT(*) FROM b", Integer.class))
                        .isEqualTo(a);
                assertThat(a).as("every commit before the backup is in it").isGreaterThanOrEqualTo(before);
            }
        } finally {
            stop.set(true);
            writer.join();
        }
    }

    private int restores;

    private JdbcTemplate restore(Path zip) throws Exception {
        Path sql = tmp.resolve("restore-" + restores + ".sql");
        try (ZipFile zf = new ZipFile(zip.toFile());
                var in = zf.getInputStream(zf.getEntry(DatabaseBackupService.SCRIPT_ENTRY))) {
            Files.copy(in, sql);
        }
        JdbcTemplate restored = new JdbcTemplate(new DriverManagerDataSource(
                "jdbc:h2:file:"
                        + tmp.resolve("restored-" + restores++ + "/stockdb").toAbsolutePath(),
                "sa",
                ""));
        restored.execute("RUNSCRIPT FROM '" + sql.toAbsolutePath() + "'");
        return restored;
    }

    @Test
    void backupAlsoContainsTheAttachmentFilesButNotUnfinishedUploads() throws Exception {
        AttachmentStorage files = files();
        String stored = files.store(7, "中文内容".getBytes(StandardCharsets.UTF_8));
        Files.writeString(files.root().resolve("idea-attachments/7/upload-in-progress.tmp"), "partial");
        DatabaseBackupService service = new DatabaseBackupService(
                fileDb(), files, tmp.resolve("backups"), 5, Duration.ofHours(24), true, tickingClock());

        Path zip = service.backupNow();

        try (ZipFile zf = new ZipFile(zip.toFile())) {
            assertThat(zf.stream().map(ZipEntry::getName))
                    .containsExactlyInAnyOrder(
                            DatabaseBackupService.SCRIPT_ENTRY, DatabaseBackupService.INFO_ENTRY, "files/" + stored);
            try (var in = zf.getInputStream(zf.getEntry("files/" + stored))) {
                assertThat(new String(in.readAllBytes(), StandardCharsets.UTF_8))
                        .isEqualTo("中文内容");
            }
        }
    }

    @Test
    void keepsOnlyTheNewestBackups() {
        DatabaseBackupService service = new DatabaseBackupService(
                fileDb(), files(), tmp.resolve("backups"), 2, Duration.ofHours(24), true, tickingClock());

        service.backupNow();
        Path second = service.backupNow();
        Path third = service.backupNow();

        List<String> names = service.listBackups().stream()
                .map(DatabaseBackupService.BackupInfo::fileName)
                .toList();
        assertThat(names)
                .containsExactly(
                        third.getFileName().toString(), second.getFileName().toString());
    }

    @Test
    void autoBackupRunsWhenNoneExistsAndSkipsWhenRecent() throws Exception {
        Path dir = tmp.resolve("backups");
        DatabaseBackupService service = new DatabaseBackupService(
                fileDb(), files(), dir, 5, Duration.ofHours(24), true, Clock.systemDefaultZone());

        service.backupIfDue();
        assertThat(service.listBackups()).hasSize(1);

        service.backupIfDue(); // newest backup is fresh -> nothing new
        assertThat(service.listBackups()).hasSize(1);
        try (var files = Files.list(dir)) {
            assertThat(files.count()).isEqualTo(1);
        }
    }

    @Test
    void autoBackupDisabledDoesNothing() {
        DatabaseBackupService service = new DatabaseBackupService(
                fileDb(), files(), tmp.resolve("backups"), 5, Duration.ofHours(24), false, Clock.systemDefaultZone());

        service.backupIfDue();

        assertThat(service.listBackups()).isEmpty();
    }
}
