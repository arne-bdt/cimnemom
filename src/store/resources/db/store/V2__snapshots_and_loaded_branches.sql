-- Each graph now has its own snapshots. The server deletes old ones, because it can calculate each state from the changes.
ALTER TABLE snapshot ADD COLUMN created timestamptz NOT NULL DEFAULT now();
CREATE INDEX snapshot_graph ON snapshot (dataset, graph, commit);
CREATE INDEX snapshot_created ON snapshot (created);
CREATE INDEX snapshot_content ON snapshot (content);

-- The branches that must be in memory. Only a user changes this. After a start, the server loads these branches again.
CREATE TABLE loaded_branch (
    dataset bigint NOT NULL REFERENCES dataset,
    branch  text NOT NULL,
    since   timestamptz NOT NULL DEFAULT now(),
    author  text NOT NULL,
    PRIMARY KEY (dataset, branch)
);
-- Until now, all branches were in memory.
INSERT INTO loaded_branch (dataset, branch, author)
SELECT dataset, name, 'cimnemom' FROM (
    SELECT DISTINCT ON (dataset, content ->> 'name') dataset, content ->> 'name' AS name, content ->> 'target' AS target
    FROM event WHERE content ->> 'type' = 'BRANCH' ORDER BY dataset, content ->> 'name', number DESC
) AS newest WHERE target IS NOT NULL;
