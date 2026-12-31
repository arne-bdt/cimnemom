# syntax=docker/dockerfile:1
# All images from one file, for example: docker build --target store .

FROM node:24-alpine AS ui
WORKDIR /build/src/ui
COPY src/ui/package.json src/ui/package-lock.json src/ui/.npmrc ./
COPY src/ui/packages ./packages
RUN npm ci
COPY src/ui ./
RUN npm run build

FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /build
COPY pom.xml ./
COPY lib/maven lib/maven
COPY src/core/pom.xml src/core/
COPY src/store/pom.xml src/store/
COPY src/nmm/pom.xml src/nmm/
COPY src/powsybl/pom.xml src/powsybl/
COPY src/converter/pom.xml src/converter/
COPY src/core/java src/core/java
COPY src/store/java src/store/java
COPY src/store/resources src/store/resources
COPY src/nmm/java src/nmm/java
COPY src/nmm/resources src/nmm/resources
COPY src/powsybl/java src/powsybl/java
COPY src/powsybl/resources src/powsybl/resources
COPY --from=ui /build/dist/ui dist/ui
RUN --mount=type=cache,target=/root/.m2 mvn -B -q package -pl src/store,src/nmm,src/powsybl -am -Dmaven.test.skip=true
# One layer for the libraries and one for the program. Most updates change only the small layer.
RUN for m in store nmm powsybl; do \
      java -Djarmode=tools -jar dist/$m/cimnemom-$m-*-app.jar extract --layers --launcher --destination /app/$m || exit 1; \
    done

FROM eclipse-temurin:25-jre-alpine AS base
LABEL org.opencontainers.image.source="https://github.com/arne-bdt/cimnemom" \
      org.opencontainers.image.licenses="Apache-2.0"
# The base image can be some weeks old. Thus get the security updates of the operating system.
# [impl->dsn~vulnerability-check~2]
RUN apk upgrade --no-cache && addgroup -S -g 10001 app && adduser -S -u 10001 -G app -h /app app
WORKDIR /app
# The volumes for the map and for large graphs get their owner from these directories.
RUN install -d -o app -g app /map /graphs
# A number, because Kubernetes can then prove that the user is not root.
USER 10001:10001
# In a container, the platform controls the access to the port. The log goes to the standard output as JSON.
ENV SERVER_ADDRESS=0.0.0.0 \
    LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError -XX:+UseCompactObjectHeaders --enable-native-access=ALL-UNNAMED -Dsun.net.inetaddr.ttl=1"

FROM base AS store
LABEL org.opencontainers.image.title="cimnemom-store" \
      org.opencontainers.image.description="A SPARQL server that keeps each version of its datasets"
COPY --from=build /app/store/dependencies/ /app/store/spring-boot-loader/ /app/store/snapshot-dependencies/ ./
COPY --from=build /app/store/application/ ./
EXPOSE 8081
HEALTHCHECK --interval=10s --timeout=3s --start-period=60s --start-interval=1s CMD ["wget", "-q", "-O", "/dev/null", "http://127.0.0.1:8081/actuator/health/readiness"]
# The store requests a complete garbage collection before it ends a query. With this option, all other requests continue in the meantime.
# [impl->dsn~query-memory~2]
ENTRYPOINT ["java", "-XX:+ExplicitGCInvokesConcurrent", "org.springframework.boot.loader.launch.JarLauncher"]

# This image only gets the map. The operator starts it.
FROM alpine:3.22 AS map-update
LABEL org.opencontainers.image.title="cimnemom-map-update" \
      org.opencontainers.image.description="Gets the background of the map from OpenStreetMap data" \
      org.opencontainers.image.source="https://github.com/arne-bdt/cimnemom" \
      org.opencontainers.image.licenses="Apache-2.0 AND BSD-3-Clause"
RUN apk upgrade --no-cache && apk add --no-cache ca-certificates && addgroup -S -g 10001 app && adduser -S -u 10001 -G app -h /app app && install -d -o app -g app /map
COPY --from=protomaps/go-pmtiles:v1.31.2 /go-pmtiles /usr/local/bin/pmtiles
COPY src/ui/public/map-licenses.txt /licenses/
COPY src/map/update.sh /usr/local/bin/map-update
USER 10001:10001
ENTRYPOINT ["sh", "/usr/local/bin/map-update"]

# This image makes the users of the demo and loads its data. Only compose.demo.yaml uses it.
FROM alpine:3.22 AS demo
LABEL org.opencontainers.image.title="cimnemom-demo" \
      org.opencontainers.image.description="Sample data and users for a demo of cimnemom" \
      org.opencontainers.image.source="https://github.com/arne-bdt/cimnemom" \
      org.opencontainers.image.licenses="Apache-2.0 AND CC-BY-SA-4.0"
RUN apk upgrade --no-cache && apk add --no-cache curl && addgroup -S -g 10001 app && adduser -S -u 10001 -G app -h /app app
COPY src/demo/setup.sh src/demo/projects.sh src/demo/LICENSE.txt src/demo/rules.ttl src/demo/*.zip /demo/
COPY tests/nmm/resources/schemas/cgmes-3.0 tests/nmm/resources/schemas/cgmes-3.0-dynamics/*.rdf /demo/schemas/
USER 10001:10001
ENTRYPOINT ["sh", "/demo/setup.sh"]

FROM eclipse-temurin:25-jre-alpine AS threads
RUN apk add --no-cache gcc musl-dev
COPY src/powsybl/native/threads.c /
RUN gcc -shared -fPIC -O2 -Wall -Werror -o /libthreads.so /threads.c

FROM base AS powsybl
LABEL org.opencontainers.image.title="cimnemom-powsybl" \
      org.opencontainers.image.description="Calculates power flows for cimnemom with PowSyBl" \
      org.opencontainers.image.licenses="Apache-2.0 AND MPL-2.0 AND LGPL-2.1-or-later"
# The matrix library of PowSyBl is native code for a different C library. It uses only functions that Alpine Linux also has, this library for C++, and threads.c.
USER root
RUN apk add --no-cache libstdc++
COPY --from=threads /libthreads.so /usr/lib/libthreads.so
ENV LD_PRELOAD=/usr/lib/libthreads.so
USER 10001:10001
COPY --from=build /app/powsybl/dependencies/ /app/powsybl/spring-boot-loader/ /app/powsybl/snapshot-dependencies/ ./
COPY --from=build /app/powsybl/application/ ./
EXPOSE 8082
HEALTHCHECK --interval=10s --timeout=3s --start-period=60s --start-interval=1s CMD ["wget", "-q", "-O", "/dev/null", "http://127.0.0.1:8082/actuator/health/readiness"]
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]

# The two modules for the checks of a workflow. Each has only a language and one file.
# [impl->dsn~example-modules~1]
FROM alpine:3.22 AS check
RUN apk upgrade --no-cache
WORKDIR /app
USER 10001:10001
ENV HOST=0.0.0.0

FROM check AS cgmes
LABEL org.opencontainers.image.title="cimnemom-cgmes" \
      org.opencontainers.image.description="Tells cimnemom which version of CGMES a study contains" \
      org.opencontainers.image.source="https://github.com/arne-bdt/cimnemom" \
      org.opencontainers.image.licenses="Apache-2.0"
USER root
RUN apk add --no-cache python3
USER 10001:10001
COPY src/checks/cgmes.py ./
EXPOSE 8084
HEALTHCHECK --interval=10s --timeout=3s --start-period=60s --start-interval=1s CMD ["wget", "-q", "-O", "/dev/null", "http://127.0.0.1:8084/description"]
ENTRYPOINT ["python3", "-B", "cgmes.py"]

FROM check AS solution
LABEL org.opencontainers.image.title="cimnemom-solution" \
      org.opencontainers.image.description="Tells cimnemom if each time of a study has a result of a power flow" \
      org.opencontainers.image.source="https://github.com/arne-bdt/cimnemom" \
      org.opencontainers.image.licenses="Apache-2.0"
USER root
RUN apk add --no-cache nodejs
USER 10001:10001
COPY src/checks/solution.mjs ./
EXPOSE 8085
HEALTHCHECK --interval=10s --timeout=3s --start-period=60s --start-interval=1s CMD ["wget", "-q", "-O", "/dev/null", "http://127.0.0.1:8085/description"]
ENTRYPOINT ["node", "solution.mjs"]

# Julia for each type of processor. The checksums come from https://julialang-s3.julialang.org/bin/checksums/julia-1.12.7.sha256.
FROM scratch AS julia-amd64
ADD --checksum=sha256:4e7e9e776634d24835250de67cde39b0d4af15bc432eb20697e6be6c28ea69e8 https://julialang-s3.julialang.org/bin/linux/x64/1.12/julia-1.12.7-linux-x86_64.tar.gz /julia.tar.gz
FROM scratch AS julia-arm64
ADD --checksum=sha256:9243c0b524c7f300883240a1ee5ea3916a30e070bff718acf8ccaee31a731ef2 https://julialang-s3.julialang.org/bin/linux/aarch64/1.12/julia-1.12.7-linux-aarch64.tar.gz /julia.tar.gz
FROM julia-${TARGETARCH} AS julia

# Julia and the libraries in compiled form. The file Manifest.toml contains the exact version of each library. GitHub keeps this stage in a cache.
FROM debian:trixie-slim@sha256:faa19aad47c2bab02ff384beff2e98af8a452d6a089015a639b502e123d48979 AS sparlectra-libraries
WORKDIR /app
ENV PATH=/opt/julia/bin:$PATH JULIA_DEPOT_PATH=/opt/depot: OPENBLAS_NUM_THREADS=1
COPY src/sparlectra/build.sh src/sparlectra/Project.toml src/sparlectra/Manifest.toml ./
RUN --mount=type=bind,from=julia,target=/julia sh build.sh libraries

# The program changes more often than the libraries.
FROM sparlectra-libraries AS sparlectra-build
COPY src/sparlectra/src src
RUN sh build.sh program && rm build.sh

# Julia needs the C library glibc, thus this image cannot use Alpine Linux. Wolfi also corrects known vulnerabilities quickly.
FROM cgr.dev/chainguard/wolfi-base:latest@sha256:0832f44406b8c9adac5783a829e2cae1daa7a7f32f56e61135f13151995385fc AS sparlectra
LABEL org.opencontainers.image.title="cimnemom-sparlectra" \
      org.opencontainers.image.description="Calculates power flows for cimnemom with Sparlectra" \
      org.opencontainers.image.source="https://github.com/arne-bdt/cimnemom" \
      org.opencontainers.image.licenses="Apache-2.0 AND MIT AND LGPL-2.1-or-later AND GPL-2.0-or-later"
# The module needs no programs of BusyBox, and they have known vulnerabilities without a correction.
RUN apk upgrade --no-cache && apk add --no-cache bash && addgroup -S -g 10001 app && adduser -S -u 10001 -G app -h /app app && apk del --no-cache wolfi-base busybox
ENV PATH=/opt/julia/bin:$PATH JULIA_DEPOT_PATH=/opt/depot: OPENBLAS_NUM_THREADS=1
COPY --from=sparlectra-build /licenses /licenses
COPY --from=sparlectra-build /opt /opt
COPY --from=sparlectra-build /app /app
WORKDIR /app
USER 10001:10001
EXPOSE 8083
# The image has no program for HTTP requests.
HEALTHCHECK --interval=10s --timeout=3s --start-period=60s --start-interval=1s CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8083 && printf 'GET /health HTTP/1.0\\r\\n\\r\\n' >&3 && read -r line <&3 && [[ $line == *' 200 '* ]]"]
# Julia itself reads no variable for its memory.
# [impl->dsn~container-limits~1]
ENTRYPOINT ["bash", "-c", "exec julia --startup-file=no --project=/app --threads=${SPARLECTRA_THREADS:-auto},1 --heap-size-hint=${SPARLECTRA_JULIA_MEMORY:-60}% -m CimnemomSparlectra"]

FROM base AS nmm
LABEL org.opencontainers.image.title="cimnemom-nmm" \
      org.opencontainers.image.description="Network model management for CIM and CGMES"
COPY --from=build /app/nmm/dependencies/ /app/nmm/spring-boot-loader/ /app/nmm/snapshot-dependencies/ ./
COPY --from=build /app/nmm/application/ ./
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --start-period=60s --start-interval=1s CMD ["wget", "-q", "-O", "/dev/null", "http://127.0.0.1:8080/actuator/health/readiness"]
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
