-- The type of a dataset: MASTER_DATA or STUDY. It never changes.
ALTER TABLE dataset_source ADD COLUMN type text NOT NULL;
-- The user who made a study. The data contains this name only after a complete copy.
ALTER TABLE dataset_source ADD COLUMN creator text;
