-- Stage 5 (docs/macro-optimization/optimization-plan.md): valuation threshold alerts and pinned manual series.
-- Never edit once released - add a new V<n> migration instead.

-- A rule watches the thermometer (series_code = 'TEMPERATURE') or any series. LEVEL_CHANGE: the thermometer moves to another level;
-- ABOVE / BELOW: the value crosses the threshold, and only goes back once it is `hysteresis` past it. A new state must be seen on
-- two different days before it counts (pending_state = 'STATE|yyyy-mm-dd').
CREATE TABLE mv_alert_rule (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    rule_type     VARCHAR(20)      NOT NULL,   -- LEVEL_CHANGE / ABOVE / BELOW
    series_code   VARCHAR(48)      NOT NULL,
    threshold     DOUBLE PRECISION,
    hysteresis    DOUBLE PRECISION DEFAULT 0 NOT NULL,
    enabled       BOOLEAN          NOT NULL,
    builtin       BOOLEAN          NOT NULL,
    state         VARCHAR(40),                 -- confirmed: ON / OFF, or the level name
    pending_state VARCHAR(60),
    updated_at    TIMESTAMP        NOT NULL
);

CREATE TABLE mv_alert (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    rule_id      BIGINT,
    alert_type   VARCHAR(30)   NOT NULL,   -- LEVEL_CHANGE / THRESHOLD_ON / THRESHOLD_OFF
    title        VARCHAR(200)  NOT NULL,
    detail       VARCHAR(2000),
    ref_date     DATE,
    acknowledged BOOLEAN       NOT NULL,
    created_at   TIMESTAMP     NOT NULL
);
CREATE INDEX idx_mv_alert_ack ON mv_alert (acknowledged);

INSERT INTO mv_alert_rule (rule_type, series_code, threshold, hysteresis, enabled, builtin, updated_at)
VALUES ('LEVEL_CHANGE', 'TEMPERATURE', NULL, 2, TRUE, TRUE, CURRENT_TIMESTAMP),
       ('ABOVE', 'TEMPERATURE', 80, 3, TRUE, TRUE, CURRENT_TIMESTAMP),
       ('BELOW', 'ERP_REAL_D', 0, 0.25, TRUE, TRUE, CURRENT_TIMESTAMP);

ALTER TABLE mv_manual_series ADD COLUMN pinned BOOLEAN DEFAULT FALSE NOT NULL;
