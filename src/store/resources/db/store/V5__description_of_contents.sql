-- The SHA-256 value of "data" and the number of its triples. Only complete contents have them. A server adds them to old contents when it needs them.
ALTER TABLE content ADD COLUMN hash bytea, ADD COLUMN triples integer;
