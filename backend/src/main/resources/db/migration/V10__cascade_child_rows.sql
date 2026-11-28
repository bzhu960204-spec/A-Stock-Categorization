-- D4 (docs/project-improvement/project-improvement-plan.md): child rows are removed by the database when their parent is
-- deleted, instead of relying on every service remembering to delete them first.
-- stock_timeline deliberately has no foreign key: it is an audit log that must outlive the stock it describes.
-- Never edit once released - add a new V<n> migration instead.

-- Rows whose parent is already gone are unreachable from the app; they would also make the constraints below fail.
DELETE FROM stock_documents   WHERE stock_id      NOT IN (SELECT id FROM stocks);
DELETE FROM industry_chains   WHERE stock_id      NOT IN (SELECT id FROM stocks);
DELETE FROM earnings_reports  WHERE stock_id      NOT IN (SELECT id FROM stocks);
DELETE FROM idea_attachments  WHERE idea_id       NOT IN (SELECT id FROM ideas);
DELETE FROM idea_comments     WHERE idea_id       NOT IN (SELECT id FROM ideas);
DELETE FROM tech_cycle_phases WHERE tech_cycle_id NOT IN (SELECT id FROM tech_cycles);

ALTER TABLE stock_documents   ADD CONSTRAINT fk_stock_documents_stock FOREIGN KEY (stock_id)
    REFERENCES stocks (id) ON DELETE CASCADE;
ALTER TABLE industry_chains   ADD CONSTRAINT fk_industry_chains_stock FOREIGN KEY (stock_id)
    REFERENCES stocks (id) ON DELETE CASCADE;
ALTER TABLE earnings_reports  ADD CONSTRAINT fk_earnings_reports_stock FOREIGN KEY (stock_id)
    REFERENCES stocks (id) ON DELETE CASCADE;
ALTER TABLE idea_attachments  ADD CONSTRAINT fk_idea_attachments_idea FOREIGN KEY (idea_id)
    REFERENCES ideas (id) ON DELETE CASCADE;
ALTER TABLE idea_comments     ADD CONSTRAINT fk_idea_comments_idea FOREIGN KEY (idea_id)
    REFERENCES ideas (id) ON DELETE CASCADE;
ALTER TABLE tech_cycle_phases ADD CONSTRAINT fk_tech_cycle_phases_cycle FOREIGN KEY (tech_cycle_id)
    REFERENCES tech_cycles (id) ON DELETE CASCADE;
