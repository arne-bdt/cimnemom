# Requirements: Operation

The decisions are in [ADR 8](../adr/0008-keep-the-events-in-postgresql.md) and [ADR 11](../adr/0011-run-in-containers.md).

### Permanent Data in a Database
`req~database~1`

Status: approved

The server must keep all permanent data in PostgreSQL.

Rationale: Operators know this database. It supplies transactions, copies and backup.

Covers:
- `feat~operation~1`
- `feat~versions~1`

Needs: dsn

### More Than One Server
`req~more-servers~1`

Status: approved

If more than one server uses the same database, the servers must not lose a change of a different server.

Rationale: A second server continues the work if the first server stops.

Covers:
- `feat~operation~1`

Needs: dsn

### Container Images
`req~container-images~1`

Status: approved

The project must supply a container image for each service.

Rationale: Each container platform can start these images.

Covers:
- `feat~operation~1`

Needs: dsn

### Health and Measurements
`req~health~1`

Status: approved

The server must tell the platform its health, its measurements and its log messages in standard formats.

Rationale: The platform can then restart a service and give an alarm.

Covers:
- `feat~operation~1`

Needs: dsn

### Settings and Passwords
`req~settings~1`

Status: approved

The server must read its settings from environment variables and its passwords from files.

Rationale: An image must not contain a password.

Covers:
- `feat~operation~1`

Needs: dsn

### Backup
`req~backup~1`

Status: approved

An operator must get a backup of all permanent data with one command. This includes the accounts, if the system has a login. The system must continue to operate during the backup.

All network models, their history and their settings in a backup must come from the same time. A backup that is not complete must not look like a complete backup.

Covers:
- `feat~operation~1`

Needs: dsn

### Restore
`req~restore~1`

Status: approved

The system must let an operator replace all data with a backup. If the backup is damaged or a service operates, the data must not change.

The data from before the restore must stay available.

Rationale: The operator can select the wrong backup.

Covers:
- `feat~operation~1`

Needs: dsn
