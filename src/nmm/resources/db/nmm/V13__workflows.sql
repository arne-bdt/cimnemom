-- The state of the workflow engine. There is no other state, thus a different server can continue each run.
CREATE TABLE workflow_run (
    id                bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- The address of the run. The other number only gives the sequence.
    public_id         uuid NOT NULL UNIQUE,
    dataset           text NOT NULL,
    branch            text NOT NULL,
    -- The dataset that contains the definition.
    source            text NOT NULL,
    name              text NOT NULL,
    -- These types keep the text. The type jsonb writes a number such as 1E300 with all its digits.
    definition        json NOT NULL,
    definition_commit uuid NOT NULL,
    start_key         text,
    -- The person whose permissions apply. "Continue" can change it.
    person            jsonb NOT NULL,
    -- The name of the person who gave the inputs.
    starter           text,
    inputs            json NOT NULL,
    scenario          json,
    status            text NOT NULL,
    reason            text,
    -- The only person who can read the reason, in addition to the users who can read all data. Null: all users of the run.
    reason_reader     text,
    created_at        timestamptz NOT NULL DEFAULT clock_timestamp(),
    started_at        timestamptz,
    ended_at          timestamptz,
    deadline          timestamptz NOT NULL
);
-- Only one run operates on a branch.
CREATE UNIQUE INDEX workflow_run_active ON workflow_run (lower(dataset), branch) WHERE status = 'RUNNING';
CREATE UNIQUE INDEX workflow_run_key ON workflow_run (lower(source), (person ->> 'name'), start_key) NULLS NOT DISTINCT WHERE start_key IS NOT NULL;
CREATE INDEX workflow_run_open ON workflow_run (lower(dataset), branch, id) WHERE status = 'QUEUED';

CREATE TABLE workflow_step (
    run           bigint NOT NULL REFERENCES workflow_run ON DELETE CASCADE,
    position      integer NOT NULL,
    -- The identifier from the definition. The engine can thus close a step whose definition it cannot read.
    step_id       text NOT NULL,
    status        text NOT NULL,
    due           timestamptz,
    limit_s       integer NOT NULL,
    -- This number never becomes smaller. It is also the attempt of the operation in the store.
    attempt       integer NOT NULL DEFAULT 0,
    failures      integer NOT NULL DEFAULT 0,
    interruptions integer NOT NULL DEFAULT 0,
    -- Attempts in sequence without an answer of the store or of the database. They only make the pause longer.
    waits         integer NOT NULL DEFAULT 0,
    round         integer NOT NULL DEFAULT 0,
    token         uuid UNIQUE,
    lease_until   timestamptz,
    deadline      timestamptz,
    input_commit  uuid,
    result_commit uuid,
    -- The temporary branch and the calculation of the last attempt.
    work          jsonb,
    result        jsonb,
    error         text,
    error_reader  text,
    progress      text,
    -- 2: an old attempt can still save. 1: only its branch and its calculation can exist. 0: closed.
    closing       smallint NOT NULL DEFAULT 0,
    started_at    timestamptz,
    ended_at      timestamptz,
    PRIMARY KEY (run, position)
);
CREATE INDEX workflow_step_ready ON workflow_step (due) WHERE status = 'READY';
CREATE INDEX workflow_step_running ON workflow_step (lease_until) WHERE status = 'RUNNING';
CREATE INDEX workflow_step_closing ON workflow_step (run) WHERE closing > 0;

CREATE TABLE workflow_event (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    run         bigint NOT NULL REFERENCES workflow_run ON DELETE CASCADE,
    step        text,
    attempt     integer,
    type        text NOT NULL,
    status_name text,
    person      text,
    message     text,
    reader      text,
    at          timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX workflow_event_run ON workflow_event (run, id);
