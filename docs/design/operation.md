# Design: Operation

The requirements are in [operation.md](../requirements/operation.md).

### Database
`dsn~database-setting~1`

Status: approved

Each service has its own PostgreSQL schema, `store` or `nmm`, and updates its tables at the start. The setting `store.database.url` or `nmm.database.url` is mandatory, because a server that forgets its data must not start by accident. The value `memory:` keeps the data only until the end of the process.

Covers:
- `req~database~1`

Needs: impl

### Health and Measurements
`dsn~health~1`

Status: approved

The paths `/actuator/health/liveness`, `/actuator/health/readiness` and `/actuator/prometheus` supply the health and the measurements. A service is ready only if it can use its database. In a container, the log is JSON on the standard output. OpenTelemetry sends traces if the operator sets an address for them.

Covers:
- `req~health~1`

Needs: impl, utest

### Container Images
`dsn~container-images~1`

Status: approved

One `Dockerfile` makes the images `cimnemom-store` and `cimnemom-nmm`. The process has the user 10001 and does not need a writable file system, except `/tmp`. The file `compose.yaml` starts the two services and PostgreSQL. Only the NMM service has a port on the computer.

Covers:
- `req~container-images~1`

### Settings and Passwords
`dsn~settings~1`

Status: approved

Spring Boot converts an environment variable such as `STORE_DATABASE_URL` to the setting `store.database.url`. Each file in `/run/secrets` is one setting. The name of the file is the name of the setting.

Covers:
- `req~settings~1`

### Backup
`dsn~backup~1`

Status: approved

The service `backup` in `compose.yaml` starts the script `src/backup/backup.sh` in the image of PostgreSQL. It calls `pg_dump` for the database of the two services, and for the database of Keycloak if `compose.login.yaml` is active. One dump shows one point in time. The dumps of the two databases start some seconds apart. This has no effect, because cimnemom refers to users only by their names.

The script writes into a directory with the ending `.incomplete`. It reads each file again, writes the SHA-256 values and then removes the ending. Only the owner can read the directory, because it contains all grid data and the encrypted passwords of the users.

A backup does not contain the passwords in `secrets`, the settings and the map. It also does not contain the files of large graphs, because the store makes them again.

Covers:
- `req~backup~1`

Needs: impl, utest

### Restore
`dsn~restore~1`

Status: approved

The service `restore` first compares the SHA-256 values. It then examines if a program uses one of the databases. If yes, it stops.

It loads the backup into new databases with the ending `_new`. If all of them are complete, it exchanges the names. The old database gets the ending `_before_restore` and stays until the next restore. Thus the restore needs free space for one more copy of the data.

After the start, the services update the tables if the backup comes from an older version. A backup from a newer version of cimnemom is not permitted, but the script does not find this.

Covers:
- `req~restore~1`

Needs: impl, utest
