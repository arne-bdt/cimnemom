# syntax=docker/dockerfile:1
# Two images from one file: docker build --target store . and docker build --target nmm .

FROM node:24-alpine AS ui
WORKDIR /build/src/ui
COPY src/ui/package.json src/ui/package-lock.json src/ui/.npmrc ./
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
COPY src/core/java src/core/java
COPY src/store/java src/store/java
COPY src/store/resources src/store/resources
COPY src/nmm/java src/nmm/java
COPY src/nmm/resources src/nmm/resources
COPY --from=ui /build/dist/ui dist/ui
RUN --mount=type=cache,target=/root/.m2 mvn -B -q package -Dmaven.test.skip=true
# One layer for the libraries and one for the program. Most updates change only the small layer.
RUN for m in store nmm; do \
      java -Djarmode=tools -jar dist/$m/cimnemom-$m-*-app.jar extract --layers --launcher --destination /app/$m || exit 1; \
    done

FROM eclipse-temurin:25-jre-alpine AS base
LABEL org.opencontainers.image.source="https://github.com/arne-bdt/cimnemom" \
      org.opencontainers.image.licenses="Apache-2.0"
RUN addgroup -S -g 10001 app && adduser -S -u 10001 -G app -h /app app
WORKDIR /app
# A number, because Kubernetes can then prove that the user is not root.
USER 10001:10001
# In a container, the platform controls the access to the port. The log goes to the standard output as JSON.
ENV SERVER_ADDRESS=0.0.0.0 \
    LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError --enable-native-access=ALL-UNNAMED"

FROM base AS store
LABEL org.opencontainers.image.title="cimnemom-store" \
      org.opencontainers.image.description="A SPARQL server that keeps each version of its datasets"
COPY --from=build /app/store/dependencies/ /app/store/spring-boot-loader/ /app/store/snapshot-dependencies/ ./
COPY --from=build /app/store/application/ ./
EXPOSE 8081
HEALTHCHECK --interval=10s --timeout=3s --start-period=60s --start-interval=1s CMD ["wget", "-q", "-O", "/dev/null", "http://127.0.0.1:8081/actuator/health/readiness"]
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]

FROM base AS nmm
LABEL org.opencontainers.image.title="cimnemom-nmm" \
      org.opencontainers.image.description="Network model management for CIM and CGMES"
COPY --from=build /app/nmm/dependencies/ /app/nmm/spring-boot-loader/ /app/nmm/snapshot-dependencies/ ./
COPY --from=build /app/nmm/application/ ./
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --start-period=60s --start-interval=1s CMD ["wget", "-q", "-O", "/dev/null", "http://127.0.0.1:8080/actuator/health/readiness"]
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
