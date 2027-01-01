-- The changes refer to their content in the same way as the snapshots. Thus a graph in more than one dataset has one content.
-- If "additions" or "deletions" is NULL, the change contains no such triples.
ALTER TABLE delta DROP COLUMN additions, DROP COLUMN deletions;
ALTER TABLE delta ADD COLUMN additions bigint, ADD COLUMN deletions bigint;
ALTER TABLE delta ADD FOREIGN KEY (additions) REFERENCES content, ADD FOREIGN KEY (deletions) REFERENCES content;
CREATE INDEX delta_additions ON delta (additions) WHERE additions IS NOT NULL;
CREATE INDEX delta_deletions ON delta (deletions) WHERE deletions IS NOT NULL;
