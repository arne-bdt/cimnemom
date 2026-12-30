-- The archive for delivered grid models. No table refers to a dataset.
CREATE TABLE delivery_archive (
    id        bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name      text NOT NULL,
    -- The profiles that a complete set needs.
    profiles  text[] NOT NULL,
    -- The longest period of one set. It is also the period of a set if an import contains only one time.
    longest_s bigint NOT NULL,
    created   timestamptz NOT NULL
);
CREATE UNIQUE INDEX delivery_archive_name ON delivery_archive (lower(name));

-- One import. Its sets exist only after its end.
CREATE TABLE delivery_run (
    id        bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    public_id uuid NOT NULL UNIQUE,
    archive   bigint NOT NULL REFERENCES delivery_archive,
    author    text NOT NULL,
    process   text,
    -- OPEN, COMPLETE or FAILED
    status    text NOT NULL,
    started   timestamptz NOT NULL,
    ended     timestamptz,
    error     text,
    -- The models that can tell the authority, the profile or the time of a difference model of this run.
    waits_for text[] NOT NULL DEFAULT '{}'
);
CREATE INDEX delivery_run_waits ON delivery_run USING gin (waits_for) WHERE status = 'COMPLETE';
CREATE INDEX delivery_run_archive ON delivery_run (archive, started, id);
CREATE INDEX delivery_run_error ON delivery_run (archive) WHERE status = 'COMPLETE' AND error IS NOT NULL;
CREATE INDEX delivery_run_open ON delivery_run (archive) WHERE status = 'OPEN';

-- The bytes of one original file. The hash is null until all blocks are there. Without it, nothing refers to the content.
CREATE TABLE delivered_content (
    id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    archive    bigint NOT NULL REFERENCES delivery_archive,
    run        bigint,
    -- The authority and the profile. A new file with the same value can use this content as its base.
    series     text,
    base       bigint REFERENCES delivered_content,
    block_size integer NOT NULL,
    hash       bytea,
    size       bigint,
    stored     bigint,
    created    timestamptz NOT NULL,
    UNIQUE (archive, hash)
);
CREATE INDEX delivered_content_base ON delivered_content (base, id) WHERE base IS NOT NULL;
CREATE INDEX delivered_content_series ON delivered_content (archive, series, id) WHERE base IS NULL AND hash IS NOT NULL;
CREATE INDEX delivered_content_open ON delivered_content (archive) WHERE hash IS NULL;

-- A part of a file, compressed with Zstandard. The dictionary is the same place in the base.
CREATE TABLE delivered_block (
    content bigint NOT NULL REFERENCES delivered_content ON DELETE CASCADE,
    number  integer NOT NULL,
    -- The hash of the original bytes. The service finds a known file with it and does not compress the file again.
    hash    bytea NOT NULL,
    data    bytea STORAGE EXTERNAL NOT NULL,
    PRIMARY KEY (content, number)
);

-- One file with its header. The columns are null if the header does not contain the value.
CREATE TABLE delivered_model (
    id             bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    archive        bigint NOT NULL REFERENCES delivery_archive,
    content        bigint NOT NULL REFERENCES delivered_content,
    -- RECEIVED, CONFLICT (the archive had this identifier with other bytes) or UNREADABLE
    status         text NOT NULL,
    problem        text,
    identifier     text,
    -- The identifier in the header of an unreadable file. The correct file can have the same one.
    unreadable_identifier text,
    is_difference  boolean NOT NULL,
    authority      text,
    -- The first short name of the profiles. The permissions use it.
    profile        text,
    profiles       text[] NOT NULL,
    valid_from     timestamptz,
    valid_to       timestamptz,
    created        timestamptz,
    version        text,
    depends_on     text[] NOT NULL,
    supersedes     text[] NOT NULL,
    -- All statements of the header, also those without a column.
    header         json,
    arrived        timestamptz NOT NULL,
    UNIQUE NULLS NOT DISTINCT (archive, identifier, content)
);
CREATE INDEX delivered_model_conflict ON delivered_model (archive, identifier) WHERE status = 'CONFLICT';
CREATE INDEX delivered_model_content ON delivered_model (content);
-- A deletion must not remove a model that a difference model needs.
CREATE INDEX delivered_model_supersedes ON delivered_model USING gin (supersedes) WHERE is_difference;

-- The files of a run, also those that the archive had before.
CREATE TABLE delivery_run_model (
    run     bigint NOT NULL REFERENCES delivery_run ON DELETE CASCADE,
    file    text NOT NULL,
    model   bigint REFERENCES delivered_model,
    -- NEW, KNOWN, CONFLICT, UNREADABLE, or DAMAGED for an archive in the archive that nobody can open
    result  text NOT NULL,
    message text,
    -- Why the file belongs to no set of this run.
    note    text,
    -- Nobody knows to which time this file belongs. Thus the sets do not show that it exists.
    is_unknown boolean NOT NULL DEFAULT false,
    -- The client can send the same file again.
    received integer NOT NULL DEFAULT 1,
    arrived timestamptz NOT NULL,
    UNIQUE NULLS NOT DISTINCT (run, file, model)
);
CREATE INDEX delivery_run_model_unknown ON delivery_run_model (run) WHERE is_unknown;
CREATE INDEX delivery_run_model_model ON delivery_run_model (model);

-- The models of one import for one authority and one time.
CREATE TABLE delivered_set (
    id               bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    archive          bigint NOT NULL REFERENCES delivery_archive,
    authority        text NOT NULL,
    valid            tstzrange NOT NULL,
    -- The models of the import that apply at this time, in the sequence of their numbers. All other models come from their dependencies.
    chosen           bigint[] NOT NULL,
    chosen_hash      bytea NOT NULL,
    -- The profiles with a model of a different time, and the starts of these models. Null if there are none.
    other_times      json,
    -- The models that a model of the set names, although the set has a newer version of them for the same time.
    old_versions     text[] NOT NULL DEFAULT '{}',
    -- In each import with this set, a file with an unknown time can belong to the period of the set.
    is_uncertain     boolean NOT NULL DEFAULT false,
    status           text NOT NULL,
    reason           text,
    missing_models   text[] NOT NULL,
    missing_profiles text[] NOT NULL,
    profiles         text[] NOT NULL,
    created          timestamptz NOT NULL,
    made             timestamptz NOT NULL,
    completed        timestamptz,
    UNIQUE (archive, authority, valid, chosen_hash)
);
CREATE INDEX delivered_set_valid ON delivered_set USING gist (valid);
CREATE INDEX delivered_set_missing ON delivered_set USING gin (missing_models) WHERE status = 'INCOMPLETE';

CREATE TABLE delivery_run_set (
    run           bigint NOT NULL REFERENCES delivery_run ON DELETE CASCADE,
    delivered_set bigint NOT NULL REFERENCES delivered_set ON DELETE CASCADE,
    is_uncertain  boolean NOT NULL,
    PRIMARY KEY (run, delivered_set)
);
CREATE INDEX delivery_run_set_set ON delivery_run_set (delivered_set);

CREATE TABLE delivered_set_model (
    delivered_set bigint NOT NULL REFERENCES delivered_set ON DELETE CASCADE,
    model         bigint NOT NULL REFERENCES delivered_model,
    PRIMARY KEY (delivered_set, model)
);
CREATE INDEX delivered_set_model_model ON delivered_set_model (model);
