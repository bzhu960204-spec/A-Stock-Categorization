-- V-D4: per-field hit monitoring and re-reading weeks parsed by an older parser.
-- missing_fields: comma-separated FS_* codes the parser did not find in a PARSED report (null = none / not parsed).
-- parser_version: FactsetClient.PARSER_VERSION that booked the row; rows written before this migration are version 1.
ALTER TABLE mv_factset_report ADD COLUMN missing_fields VARCHAR(300);
ALTER TABLE mv_factset_report ADD COLUMN parser_version INT DEFAULT 1 NOT NULL;
UPDATE mv_factset_report SET missing_fields = SUBSTRING(message, 10) WHERE status = 'PARSED' AND message LIKE 'missing: %';
