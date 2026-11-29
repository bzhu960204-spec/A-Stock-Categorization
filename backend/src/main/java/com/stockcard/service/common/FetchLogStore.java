package com.stockcard.service.common;

import com.stockcard.entity.FetchLogBase;
import com.stockcard.repository.FetchLogRepository;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * One monitor's fetch log (V-B1's "FetchLogger"): rows are written through JPA (flushed at once, so the grouped JDBC reads below see
 * them inside a surrounding transaction), and the per-source status queries are a fixed number of grouped SQL statements instead of
 * three queries per source (L-B2, V-B2).
 */
public class FetchLogStore<E extends FetchLogBase> implements SyncRunner.LogStore {

    /** A fetch-log row reduced to what the status and back-off logic need. */
    public record Row(
            long id,
            String source,
            String mode,
            String status,
            String message,
            LocalDateTime startedAt,
            LocalDateTime finishedAt) {

        SourceHealth.Attempt attempt() {
            return new SourceHealth.Attempt(status, ThrottledHttp.redact(message), finishedAt);
        }
    }

    private final FetchLogRepository<E> repo;
    private final Supplier<E> factory;
    private final JdbcTemplate jdbc;
    private final String table;

    /** {@code table} is a constant from code, never user input. */
    public FetchLogStore(FetchLogRepository<E> repo, Supplier<E> factory, JdbcTemplate jdbc, String table) {
        this.repo = repo;
        this.factory = factory;
        this.jdbc = jdbc;
        this.table = table;
    }

    @Override
    public long start(String runId, String source, String mode, LocalDate from, LocalDate to, LocalDateTime at) {
        E entry = factory.get();
        entry.setRunId(runId);
        entry.setSource(source);
        entry.setMode(mode);
        entry.setRangeFrom(from);
        entry.setRangeTo(to);
        entry.setStartedAt(at);
        entry.setStatus("RUNNING");
        return repo.saveAndFlush(entry).getId();
    }

    @Override
    public void finish(long id, String status, int rows, String message, LocalDateTime at) {
        E entry = repo.findById(id).orElseThrow();
        entry.setStatus(status);
        entry.setRowsUpserted(rows);
        entry.setFinishedAt(at);
        entry.setMessage(message);
        repo.saveAndFlush(entry);
    }

    @Override
    public int failRunning(String message, LocalDateTime at) {
        List<E> stale = repo.findByStatus("RUNNING");
        for (E entry : stale) {
            entry.setStatus("FAILED");
            entry.setFinishedAt(at);
            entry.setMessage(message);
        }
        repo.saveAllAndFlush(stale);
        return stale.size();
    }

    @Override
    public Optional<SyncRunner.RunSummary> lastRun() {
        return repo.findFirstByRunIdNotNullOrderByIdDesc().map(newest -> {
            List<E> rows = repo.findByRunIdOrderByIdAsc(newest.getRunId());
            List<SyncRunner.SourceResult> sources = new ArrayList<>();
            boolean full = false;
            boolean running = false;
            LocalDateTime finished = null;
            for (E r : rows) {
                sources.add(new SyncRunner.SourceResult(
                        r.getSource(),
                        r.getMode(),
                        r.getStatus(),
                        r.getRowsUpserted(),
                        r.getMessage(),
                        r.getStartedAt(),
                        r.getFinishedAt()));
                full |= "FULL".equals(r.getMode());
                running |= "RUNNING".equals(r.getStatus());
                if (r.getFinishedAt() != null
                        && (finished == null || r.getFinishedAt().isAfter(finished))) finished = r.getFinishedAt();
            }
            return SyncRunner.RunSummary.of(
                    newest.getRunId(),
                    full ? "FULL" : "INCREMENTAL",
                    null,
                    rows.get(0).getStartedAt(),
                    running ? null : finished,
                    running,
                    sources);
        });
    }

    public List<E> recent() {
        return repo.findTop20ByOrderByIdDesc();
    }

    /** The newest {@code perSource} rows of every source, newest first, in one query. */
    public Map<String, List<Row>> recentBySource(int perSource) {
        String sql = "SELECT id, source, mode, status, message, started_at, finished_at FROM ("
                + "SELECT l.*, ROW_NUMBER() OVER (PARTITION BY source ORDER BY id DESC) AS rn FROM " + table + " l) t "
                + "WHERE rn <= ? ORDER BY source, id DESC";
        Map<String, List<Row>> out = new LinkedHashMap<>();
        jdbc.query(
                sql,
                rs -> {
                    Row row = new Row(
                            rs.getLong("id"),
                            rs.getString("source"),
                            rs.getString("mode"),
                            rs.getString("status"),
                            rs.getString("message"),
                            toLocal(rs.getTimestamp("started_at")),
                            toLocal(rs.getTimestamp("finished_at")));
                    out.computeIfAbsent(row.source(), k -> new ArrayList<>()).add(row);
                },
                perSource);
        return out;
    }

    /** Health (failure streak) of every source from the rows of {@link #recentBySource}. */
    public static Map<String, SourceHealth> health(Map<String, List<Row>> recent) {
        Map<String, SourceHealth> out = new HashMap<>();
        recent.forEach((source, rows) ->
                out.put(source, SourceHealth.of(rows.stream().map(Row::attempt).toList())));
        return out;
    }

    /** Finish time of each source's newest row with one of {@code statuses}. */
    public Map<String, LocalDateTime> lastFinishedBySource(Collection<String> statuses) {
        String in = String.join(",", statuses.stream().map(s -> "?").toList());
        String sql = "SELECT source, finished_at FROM " + table + " WHERE id IN (SELECT MAX(id) FROM " + table
                + " WHERE status IN (" + in + ") GROUP BY source)";
        Map<String, LocalDateTime> out = new HashMap<>();
        jdbc.query(
                sql,
                rs -> {
                    out.put(rs.getString("source"), toLocal(rs.getTimestamp("finished_at")));
                },
                statuses.toArray());
        return out;
    }

    /** Finish time of the newest row (any source) with one of {@code statuses}. */
    public Optional<LocalDateTime> lastFinished(Collection<String> statuses) {
        String in = String.join(",", statuses.stream().map(s -> "?").toList());
        List<Timestamp> found = jdbc.queryForList(
                "SELECT finished_at FROM " + table + " WHERE id = (SELECT MAX(id) FROM " + table + " WHERE status IN ("
                        + in + "))",
                Timestamp.class,
                statuses.toArray());
        return found.isEmpty() ? Optional.empty() : Optional.ofNullable(toLocal(found.get(0)));
    }

    /** How many {@code mode} runs of {@code source} started at or after {@code since} (caps the automatic FULL rebuilds). */
    public int countStarted(String source, String mode, LocalDateTime since) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE source = ? AND mode = ? AND started_at >= ?",
                Integer.class,
                source,
                mode,
                Timestamp.valueOf(since));
        return n == null ? 0 : n;
    }

    private static LocalDateTime toLocal(Timestamp ts) {
        return ts == null ? null : ts.toLocalDateTime();
    }
}
