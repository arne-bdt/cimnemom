# Design: Local Operation

The requirements are in [local-operation.md](../requirements/local-operation.md).

### Protection from Web Pages
`dsn~browser-protection~4`

Status: approved

Each service listens on `127.0.0.1`. In a container, it listens on all addresses, and `compose.yaml` gives the port only to the same computer.

A filter examines each request before all other code. It rejects a host name that is not in the configuration, because an attacker can point a different name to this computer. The names of the same computer are always permitted. The paths below `/actuator` accept each host name, because a platform uses the IP address of the container.

If the request has an `Origin` header, the filter accepts only the service itself and the configured origins. The configured origins can use only `/{dataset}/sparql`, and only to send queries. A browser sends no origin for some requests, for example for an image. The filter rejects them if `Sec-Fetch-Site` is `cross-site`. The exceptions are links to the start page `/`, to the start of the login and to the return from the login server. They contain no data.

Covers:
- `req~local-only~1`
- `req~web-pages~1`
- `req~book-queries~1`

Needs: impl, utest

### No Remote Access
`dsn~no-remote-access~1`

Status: approved

The server disables `SERVICE` in Jena for all queries and shapes, and rejects `LOAD`. It also disables functions whose names start with `java:`, because Jena loads a Java class for them.

Covers:
- `req~no-remote~1`

Needs: impl, utest

### Headers of the Answers
`dsn~response-headers~1`

Status: approved

The NMM service sends the headers `Content-Security-Policy`, `X-Content-Type-Options`, `X-Frame-Options` and `Referrer-Policy` with each answer. It does this with and without the login. The first header contains the rules of the start page, and it also rejects frames.

Covers:
- `req~response-headers~1`

Needs: impl, utest
