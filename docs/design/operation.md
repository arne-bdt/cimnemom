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
