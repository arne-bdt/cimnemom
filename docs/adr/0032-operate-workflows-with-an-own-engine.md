# 32. Operate workflows with an own engine

Date: 2026-12-28

## Status

Accepted. The project owner decided on 2026-12-28, after a comparison with prototypes: "Continue with our own engine. Workflows are needed in master data and studies."

## Context

cimnemom must do work in a sequence: copy data, validate it, and calculate a power flow. The state must survive a stop of the service, of the store, of the database and of a module. A user must see each step and cancel a run. The requirements are in [workflows.md](../requirements/workflows.md).

Each step that changes data makes a commit in the store. The store is a different process. Thus no engine can save its state and the commit in one transaction.

## Options

The concept for workflows contains the [measurements and the test results](../studies/workflows-and-modules.md#comparison).

1. An own engine in the NMM service, with its state in PostgreSQL. It needs no new container and no library. But approximately 1200 lines are difficult code, and no community finds its rare errors. The prototype had 14 errors.
2. Operaton in the NMM service. It is the best existing product, with timers, tasks for persons and history. It operates only with external tasks here. It adds a second model, its own tables and its updates. The format, the editor, the branches, the keys, the permissions and the merge stay our work.
3. DBOS in the NMM service. It is a small library. It needs our own interpreter for the definitions, and a run waits for its own server.
4. A separate server, for example Temporal or Conductor. This is good for many servers and long steps. It adds a container with its own data and its own rights.

A rule engine is not an option, because it has [no permanent sequence](../studies/workflows-and-modules.md#is-a-rule-engine-the-right-tool).

## Decision

We will use option 1.

### Conditions

These conditions are a part of the decision. A change of one of them needs a new ADR.

1. **Random stops stay in the tests.** A test stops the service, the store, the database and the modules at random times. A short form of approximately one minute operates in each CI run. A person starts the long form.
2. **Each step first searches for its own commit.** The store knows the name of the operation.
3. **The store examines the attempt at the merge.** Thus an old attempt cannot save data late. It also cannot make a dataset late. The same rule applies to the tables of the NMM service: a transaction examines the attempt before it changes them.
4. **The functions have a limit.** The engine has no loops, no scripts, no expressions with code, no compensation, and no workflow in a workflow.
5. **Definitions and modules contain no details of the engine.** Thus a different engine can replace it.
6. **Each known error has a test.** This applies to the 14 errors of the prototype and to each new one.

### When we change the decision

We select Operaton if users need one of these functions: workflows in workflows, compensation, tasks for persons with deputies, or the exchange of BPMN models. We also change if the random test continues to find errors.

## Consequences

- Workflows operate in all installations, without a new container and without a new library.
- The store gets one new general function: [named operations](../design/versions.md#named-operations). It knows nothing about workflows.
- The engine is code that only this project tests. An error in it can stop runs. The rules for the commits limit the damage: a step saves its data completely one time, or not at all.
- Each new function of the engine needs a comparison with condition 4 first.
- The project must operate the long random test after each change of the engine.
- Nobody tested the engine for many days, with a backup during a run, or with a real merge. The first two tests must follow before productive use. The random test contains real merges.
