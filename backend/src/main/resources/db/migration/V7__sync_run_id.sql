-- C3: every fetch-log row belongs to one sync run, so /sync/status can report "this run" instead of guessing from the newest rows.
-- Rows written before this migration have no run id.
ALTER TABLE liquidity_fetch_log ADD COLUMN run_id VARCHAR(36);
CREATE INDEX idx_liquidity_fetch_log_run ON liquidity_fetch_log (run_id);
CREATE INDEX idx_liquidity_fetch_log_source ON liquidity_fetch_log (source, id);

ALTER TABLE mv_fetch_log ADD COLUMN run_id VARCHAR(36);
CREATE INDEX idx_mv_fetch_log_run ON mv_fetch_log (run_id);
CREATE INDEX idx_mv_fetch_log_source ON mv_fetch_log (source, id);
