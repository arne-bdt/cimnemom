# Requirements: Security Log

### Security Events
`req~security-events~1`

Status: approved

The system must record these events:

- each login, each failed login and each logout
- each request that the server rejects because of a missing permission
- each change of permissions, settings and accounts, also if it fails
- each approval, merge and deletion
- each start and each planned stop of a service

Covers:
- `feat~security-log~1`

Needs: dsn

### Content of an Event
`req~security-event-content~1`

Status: approved

Each event must contain the time in UTC, the source address, the user, the action and its result.

An event must not contain passwords, tokens or data of a network model. The input of a user must not add a false event or a false value to the log.

Covers:
- `feat~security-log~1`

Needs: dsn

### Receiver of the Security Log
`req~security-log-receiver~1`

Status: approved

The system must send the events to an external log system if the operator selects one.

Rationale: An attacker who controls the server can change a log on the same server.

Covers:
- `feat~security-log~1`

Needs: dsn
