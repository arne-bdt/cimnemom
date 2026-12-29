-- A study had the name "scenario" before. The definition of a run keeps its text, and the service reads the old words in it.
ALTER TABLE workflow_run RENAME COLUMN scenario TO study;
-- The values for the copy: the member with the request of the user also gets the new name. A run that waits can then continue.
UPDATE workflow_run SET study = (SELECT json_object_agg(CASE key WHEN 'scenario' THEN 'study' ELSE key END, value) FROM json_each(study))
    WHERE json_typeof(study) = 'object';
