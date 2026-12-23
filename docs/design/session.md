# Design: Session

The requirements are in [session.md](../requirements/session.md).

### Session Store
`dsn~session-store~1`

Status: approved

The session store keeps the data and the stop time of each session in a hash table in memory.
The read time does not increase with the number of sessions.

Covers:
- `req~keep-session-data~1`
- `req~session-read-time~1`

Needs: impl, utest

### Session Expiry
`dsn~session-expiry~1`

Status: approved

Before each read, the session store deletes the session if its stop time is more than 30 seconds ago.
A periodic task deletes all other old sessions.

Covers:
- `req~delete-old-session-data~1`

Needs: impl, utest
