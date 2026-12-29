-- An import in the background has a row before its commit. After a restart, the service continues with these columns.
ALTER TABLE exchange ADD COLUMN branch text;
ALTER TABLE exchange ADD COLUMN before_commit uuid;
ALTER TABLE exchange ADD COLUMN description text;
CREATE INDEX exchange_saving ON exchange (id) WHERE result = 'SAVING';
CREATE INDEX exchange_import ON exchange (commit) WHERE type = 'IMPORT';
