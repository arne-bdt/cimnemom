-- The type of a dataset: MASTER_DATA or STUDY. Without a value, nobody selected a type, and an administrator can do it later.
ALTER TABLE dataset_source ADD COLUMN type text;
-- The user who made a study. The data contains this name only after a complete copy.
ALTER TABLE dataset_source ADD COLUMN creator text;
-- Only the copy of a study writes a different source. Thus these datasets are studies, and no person must decide it.
UPDATE dataset_source SET type = 'STUDY' WHERE source <> dataset;
