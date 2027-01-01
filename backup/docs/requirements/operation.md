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

Rationale: An operator can start a new server by accident before the old one stops. The data must stay correct.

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
`req~health~2`

Status: approved

The server must tell the platform its health, its measurements and its log messages in standard formats. It must also answer a question about its health while it does very much work.

Rationale: The platform can then restart a service and give an alarm. A service that only works must not get a restart, because this deletes unsaved data.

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

### Each Limit Has a Setting
`req~limit-settings~1`

Status: approved

The administrator must be able to change each limit of a service in a configuration file. This includes sizes, times, and the numbers of threads and requests.

- Each limit has a default. The documentation contains the default and the permitted values.
- A service must not start with an incorrect value. The message must contain the setting, the value and the permitted values.
- A limit that protects a service must not have a value for "no limit".
- At its start, a service must write its effective limits into the log. The log must not contain passwords.

Rationale: The computers of the users have different sizes. Without a setting, a user must change the program.

Covers:
- `feat~operation~1`

Needs: dsn

### Visible Limits
`req~visible-limits~1`

Status: approved

If a limit hides a part of a result, or if the system omits a check because of a limit, the user must see it. The message must tell what is absent, and what the user or the administrator can do.

Rationale: A result that looks complete, but is not complete, causes incorrect decisions.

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

### Older Version
`req~newer-tables~1`

Status: approved

If a newer version of cimnemom changed the tables, an older version must not use them. The message must tell the operator what to do.

Rationale: The older version does not know the changes, and could damage the data.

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

### Encrypted Access
`req~encrypted-access~1`

Status: approved

The project must supply a configuration with encrypted connections for access from the network. Only the necessary port can be open. The administration of the accounts must not be available from the network.

Rationale: Without encryption, a person in the network can read data and sessions.

Covers:
- `feat~operation~1`

Needs: dsn

### Lists of All Parts
`req~parts-lists~1`

Status: approved

The project must supply a list of all parts for each program and each image. The format must be a standard for a software bill of materials (SBOM).

Rationale: An operator can then find out if a new vulnerability has an effect on the installation.

Covers:
- `feat~operation~1`

Needs: dsn

### Known Vulnerabilities
`req~known-vulnerabilities~1`

Status: approved

The project must compare all parts with a public database of known vulnerabilities. It must do this for each change and each week.

If a part of our own programs or images has a known vulnerability, the test must fail.

Rationale: Most vulnerabilities become known after a release.

Covers:
- `feat~operation~1`

Needs: dsn

### Demo
`req~demo~2`

Status: approved

One command must start a complete system with a login, one user for each role, and sample data. It must not need a preparation. It must not change the data of a different installation.

The sample data must be one dataset with master data and one study of it. The master data must contain projects, a diagram and rules. The study must contain the results of a power flow.

Because the passwords are public, only the same computer can connect to the demo.

Rationale: A person can then try the roles, the reviews and the permissions in some minutes. The person also sees the difference between master data and a study.

Covers:
- `feat~operation~1`

Needs: dsn

### Size of a Request
`req~request-limits~1`

Status: approved

The server must limit the size of each request that it keeps in memory. The operator can change the limits. If a request is too large, the server must reject it and report the cause.

A user who can only read data must not be able to send large requests. Changes and imports can be larger.

Rationale: Without a limit, one user can fill the memory and stop the server for all users.

Covers:
- `feat~operation~1`

Needs: dsn

### Growth of a Text
`req~text-growth~1`

Status: approved

A short text must not need very much memory or time while the server reads it. The server must reject a text whose names become much longer than the text itself, and report the cause. This applies to queries, updates, shapes and files.

Rationale: The limit for the size of a request does not limit what the text becomes in the memory.

Covers:
- `feat~operation~1`

Needs: dsn

### Limits for Files
`req~file-limits~1`

Status: approved

The server must reject a file or an archive that needs much more memory or time than usual data of the same size. An incorrect or slow import of one user must not stop the imports of the others. The answer must name the limit, and a rejected import must change nothing. The operator can change the limits.

Rationale: Files come from other companies and from programs with errors. A small file can fill the memory, or use the processors for a long time.

Covers:
- `feat~operation~1`

Needs: dsn

### Size of the Log
`req~log-size~2`

Status: approved

The server must limit the number of lines that the texts of one request add to the log. The log must tell how many warnings it does not contain.

Rationale: A file with many warnings, or an archive with many files, must not fill the disk.

Covers:
- `feat~operation~1`

Needs: dsn

### Work at the Same Time
`req~concurrent-work~2`

Status: approved

The server must limit the number of queries, updates, validations and calculations at the same time, also for each user. This includes the validations that wait. The operator can change the limits.

Rationale: The work of one user must not stop the work of the others.

Covers:
- `feat~operation~1`

Needs: dsn

### Isolation of the Calculation Modules
`req~module-isolation~1`

Status: approved

A module for calculations must reach only the service that gives it work. It must not reach the store and the database.

Rationale: The modules contain large libraries of other projects. An error in one of them must not open all data.

Covers:
- `feat~operation~1`
- `feat~power-flow~1`

Needs: dsn
