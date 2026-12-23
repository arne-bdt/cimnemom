# 1. Record architecture decisions

Date: 2026-12-22

## Status

Accepted

## Context

Coding agents do not remember the reason for a decision from one session to the next.
Without a record, an agent can change a decision by accident.

## Options

1. Record decisions in ADRs: a small quantity of work, and a clear history.
2. Record decisions in arc42 only: fewer files, but no history.

## Decision

We will record each important decision in one short ADR. A person or an agent accepts it. A person examines the decisions of agents in `docs/review.md`.

## Consequences

An agent reads the index first and opens only the applicable ADR. The team must keep the index correct.
