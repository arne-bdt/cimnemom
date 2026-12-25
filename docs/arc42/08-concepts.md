# 8. Concepts

- **Errors:** see `dsn~error-responses~1`.
- **Security:** see [local-operation.md](../design/local-operation.md) and [login.md](../design/login.md).
- **Operation:** see [operation.md](../design/operation.md).
- **Tests of the services:** `ServerTest` sends real HTTP requests to the NMM service, which uses a real store. `PostgresVersionStoreTest` starts a PostgreSQL container and thus needs Docker. The tests contain only small invented models.
