-- A workflow has its own permissions. The approval of an administrator applies to one definition. A run from before this change has no hash,
-- thus it never has an approval, and its next step fails with a clear message.
ALTER TABLE workflow_run ADD COLUMN definition_hash text;
-- The permissions of the person have no effect on a run now.
UPDATE workflow_run SET person = person - 'roles' - 'groups';
