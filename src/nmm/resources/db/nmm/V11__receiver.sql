-- The system or the organization that gets an export. It is empty for an import, and if the user did not name it.
ALTER TABLE exchange ADD COLUMN receiver text;
CREATE INDEX exchange_receiver ON exchange (lower(dataset), receiver, id) WHERE receiver IS NOT NULL;
