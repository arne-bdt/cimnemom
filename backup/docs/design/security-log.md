# Design: Security Log

The requirements are in [security-log.md](../requirements/security-log.md).

### Events of the Services
`dsn~security-events~2`

Status: approved

The services write each event with the logger `security`. One request makes a maximum of one event.

| Action | When |
|---|---|
| `login`, `logout`, `session-end` | A browser logs in or out, or its session ends. A failed login also has the action `login`. |
| `notice` | A user confirms the notice after a login. |
| `authentication` | A program sends a token that is not valid. |
| `access-denied` | A request gets the status 403, or it names a dataset that the user cannot see. |
| `permission-change` | An administrator changes the permissions. |
| `configuration-change` | A request needs the right "Configure", "Rules" or "Approve" and changes something, for example a schema, a rule set or a tag. |
| `merge`, `review`, `project`, `deletion` | A merge, a step of a [review](reviews.md) or a [project](projects.md), or the deletion of a branch or a dataset |
| `start`, `stop` | A service is ready, or it stops as planned. |

The log does not contain usual reads and edits. The [history](versions.md) already contains the author of each commit. It also does not contain each valid token of a program, because Keycloak records the token when it supplies it.

Keycloak records all events about passwords and accounts, for example a new user or a new role. The file `compose.login.yaml` sets the level of its successful events, thus they are in its log.

Covers:
- `req~security-events~1`

Needs: impl, utest

### Fields of an Event
`dsn~security-event-fields~1`

Status: approved

The names come from the [Elastic Common Schema](https://www.elastic.co/docs/reference/ecs): `event.action`, `event.outcome`, `event.reason`, `user.name`, `source.ip`, `http.request.method`, `url.path` and `http.response.status_code`. The level is `INFO` for a success and `WARN` for a failure. The usual setting for the log level has no effect on these events. The log system adds the time in UTC and the name of the service.

An event contains the path of the address, but not its parameters, because they can contain data or a code of the login. The service replaces control characters and quotation marks in each value, and it limits the length to 300 characters. Without a login, the user is `anonymous`, because the service does not know if the name from the client is correct.

Behind a proxy, the source address is correct only with the [settings for a proxy](../operator-guide.md#encrypt-the-connections).

Covers:
- `req~security-event-content~1`

Needs: impl, utest

### Transport of the Events
`dsn~security-log-transport~1`

Status: approved

In a container, the events go to the standard output as JSON, together with the other messages. The platform collects them. A filter for the logger `security` selects them.

The setting `security-log.syslog` contains the host and the port of a syslog server. The service then also sends each event there with the protocol of RFC 3164 and the facility `authpriv`. It uses the class of Logback for this. If the name of the host is not known, the service does not start.

Syslog uses UDP, thus the network can lose an event, and there is no encryption. For a safe transport, the platform collects the standard output.

Covers:
- `req~security-log-receiver~1`

Needs: impl, utest
