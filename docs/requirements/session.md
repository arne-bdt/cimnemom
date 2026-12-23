# Requirements: Session

### Keep Session Data
`req~keep-session-data~1`

Status: approved

When a connection stops, the server must keep the session data for 30 seconds.

Rationale: Most network failures are shorter than 30 seconds.

Covers:
- `feat~session-continuity~1`

Needs: dsn

### Delete Old Session Data
`req~delete-old-session-data~1`

Status: approved

When the session data is older than 30 seconds, the server must delete the data.

Rationale: Old data uses memory and is a privacy risk.

Covers:
- `feat~session-continuity~1`

Needs: dsn

### Session Read Time
`req~session-read-time~1`

Status: approved

When the store contains 10,000 sessions, the server must read one session in less than 10 milliseconds.

Rationale: A user must not see a delay when the client connects again.

Covers:
- `feat~session-continuity~1`

Needs: dsn, itest
