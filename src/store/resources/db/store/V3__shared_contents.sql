-- The changes now refer to their content in the same way as the snapshots. Thus a graph in more than one dataset has one content.
-- If "additions" or "deletions" is NULL, the change contains no such triples.
ALTER TABLE delta RENAME COLUMN additions TO added;
ALTER TABLE delta RENAME COLUMN deletions TO deleted;
ALTER TABLE delta ADD COLUMN additions bigint, ADD COLUMN deletions bigint;
UPDATE delta SET additions = nextval(pg_get_serial_sequence('content', 'id')), deletions = nextval(pg_get_serial_sequence('content', 'id'));
INSERT INTO content (id, data) OVERRIDING SYSTEM VALUE
    SELECT additions, added FROM delta UNION ALL SELECT deletions, deleted FROM delta;
ALTER TABLE delta DROP COLUMN added, DROP COLUMN deleted;
ALTER TABLE delta ADD FOREIGN KEY (additions) REFERENCES content, ADD FOREIGN KEY (deletions) REFERENCES content;
CREATE INDEX delta_additions ON delta (additions) WHERE additions IS NOT NULL;
CREATE INDEX delta_deletions ON delta (deletions) WHERE deletions IS NOT NULL;
