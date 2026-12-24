# 11. Run in containers

Date: 2026-12-24

## Status

Accepted

## Context

The system now has two services and a database. The project owner wants containers with Docker or Podman, Compose files, and the recommendations of the Cloud Native Computing Foundation (CNCF). See `req~container-images~1` and `req~health~1`.

## Options

1. One `Dockerfile` with Java images from Eclipse Temurin and Alpine Linux. Each person can read it. The disadvantage is that we must update the base images.
2. Cloud Native Buildpacks, a CNCF project that Spring Boot supports. It needs no `Dockerfile`. The disadvantages are larger images and a build that is difficult to change.
3. Images without a shell. They have fewer parts that can have a security error. The disadvantage is that a health check in Compose needs an additional program.

## Decision

We will use option 1. The images obey these recommendations:

- The format is OCI, with labels for the source and the license.
- The process is not root, has no Linux capabilities and has a file system that it can only read.
- The settings come from environment variables, and the passwords from files.
- The health is available for liveness and readiness. The measurements have the Prometheus format. OpenTelemetry supplies traces.
- The log is JSON on the standard output.
- A service completes its open requests before it stops.

The file `compose.yaml` starts all parts on one computer.

## Consequences

The same images can operate on Kubernetes. The project does not contain files for Kubernetes at this time.
We tested the Compose file with Docker, but not with Podman.
