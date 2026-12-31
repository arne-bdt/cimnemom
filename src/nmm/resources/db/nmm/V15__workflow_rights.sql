-- A workflow has its own permissions. The approval of an administrator applies to one definition.
ALTER TABLE workflow_run ADD COLUMN definition_hash text NOT NULL;
