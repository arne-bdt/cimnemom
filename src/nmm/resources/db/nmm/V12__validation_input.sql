-- The hash of all facts that have an effect on the results, and the hash of the rule set, the branch, the authorities and the time.
-- A validation from an older version of cimnemom has no such values, thus a quality gate does not use it.
ALTER TABLE validation ADD COLUMN input text, ADD COLUMN scope text;
CREATE INDEX validation_input ON validation (dataset, input, id) WHERE done;
CREATE INDEX validation_scope ON validation (dataset, scope, id) WHERE done;
