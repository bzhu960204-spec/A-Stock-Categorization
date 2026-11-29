package com.stockcard.service.common;

import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Upserts a source's observations (V-B1's "ObservationWriter"). A FULL back-fill is tens of thousands of rows, so they are written in
 * transactions of {@link #CHUNK} rows instead of one transaction per source (L-B3): a late failure keeps what was written and
 * never holds a huge transaction open. Inside a surrounding transaction the chunks simply join it.
 */
public class ObservationWriter {

    public record Obs(LocalDate date, double value, boolean estimate) {}

    static final int CHUNK = 5000;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final String sql;
    private final boolean withEstimate;
    private final Clock clock;

    /** {@code table} is a constant from code; it must have (series_code, obs_date, obs_value, source, fetched_at[, estimate]). */
    public ObservationWriter(
            JdbcTemplate jdbc, PlatformTransactionManager txManager, String table, boolean withEstimate, Clock clock) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(txManager);
        this.withEstimate = withEstimate;
        this.clock = clock;
        this.sql = withEstimate
                ? "MERGE INTO " + table
                        + " (series_code, obs_date, obs_value, source, estimate, fetched_at) KEY (series_code, obs_date) VALUES (?, ?, ?, ?, ?, ?)"
                : "MERGE INTO " + table
                        + " (series_code, obs_date, obs_value, source, fetched_at) KEY (series_code, obs_date) VALUES (?, ?, ?, ?, ?)";
    }

    /** Writes every point of every series (dropping undated or non-finite ones); returns the number of rows written. */
    public <P> int write(String source, Map<String, List<P>> series, Function<P, Obs> toObs) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now(clock));
        List<Object[]> rows = new ArrayList<>();
        series.forEach((code, points) -> {
            for (P p : points) {
                Obs o = toObs.apply(p);
                if (o.date() == null || !Double.isFinite(o.value())) continue;
                rows.add(
                        withEstimate
                                ? new Object[] {code, Date.valueOf(o.date()), o.value(), source, o.estimate(), now}
                                : new Object[] {code, Date.valueOf(o.date()), o.value(), source, now});
            }
        });
        for (int i = 0; i < rows.size(); i += CHUNK) {
            List<Object[]> chunk = rows.subList(i, Math.min(rows.size(), i + CHUNK));
            tx.executeWithoutResult(status -> jdbc.batchUpdate(sql, new BatchPreparedStatementSetter() {
                @Override
                public void setValues(PreparedStatement ps, int index) throws SQLException {
                    Object[] row = chunk.get(index);
                    for (int c = 0; c < row.length; c++) ps.setObject(c + 1, row[c]);
                }

                @Override
                public int getBatchSize() {
                    return chunk.size();
                }
            }));
        }
        return rows.size();
    }
}
