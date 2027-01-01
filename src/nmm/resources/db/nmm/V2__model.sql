-- The register: one row for each exchanged model. The name of the dataset is in lower case.
CREATE TABLE model (
    id       bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    dataset  text NOT NULL,
    model    text NOT NULL,
    graph    text NOT NULL,
    revision uuid NOT NULL,
    version  text,
    time     timestamptz NOT NULL,
    type     text NOT NULL,
    header   text NOT NULL,
    -- A user gave the scenario time for this export.
    has_user_time boolean NOT NULL DEFAULT false,
    UNIQUE (dataset, model)
);
CREATE INDEX model_graph ON model (dataset, graph, id);
-- Two servers cannot both export the same version. An import has the version of the sender, which can be equal by accident.
CREATE UNIQUE INDEX model_version ON model (dataset, graph, version) WHERE type = 'EXPORT';
