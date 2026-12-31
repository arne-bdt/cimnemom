-- A subscription for all runs needs entries in a sequence without a late one. The number of an entry does not give it: a transaction can get a small
-- number and end late. Thus one transaction after the other gives the positions, and only to entries that all readers can see.
ALTER TABLE workflow_event ADD COLUMN position bigint;
-- The commit of a step that is complete.
ALTER TABLE workflow_event ADD COLUMN result_commit uuid;
UPDATE workflow_event SET position = id;
CREATE UNIQUE INDEX workflow_event_position ON workflow_event (position);
CREATE INDEX workflow_event_new ON workflow_event (id) WHERE position IS NULL;
CREATE TABLE workflow_position (
    last bigint NOT NULL
);
INSERT INTO workflow_position SELECT coalesce(max(id), 0) FROM workflow_event;

-- The numbers that belong to the text of the progress: 14 of 24.
ALTER TABLE workflow_step ADD COLUMN progress_done integer;
ALTER TABLE workflow_step ADD COLUMN progress_total integer;
