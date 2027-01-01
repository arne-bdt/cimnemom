-- A content can now be the difference from a similar complete graph: the triples of "base" without "removed", and with "data".
-- A base never has a base itself.
ALTER TABLE content ADD COLUMN base bigint REFERENCES content, ADD COLUMN removed bytea;
ALTER TABLE content ALTER COLUMN removed SET STORAGE EXTERNAL;
CREATE INDEX content_base ON content (base) WHERE base IS NOT NULL;
