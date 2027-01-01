# The complete trial in one image: the server, the pages and the components. "docker compose up --build --wait" uses it.
FROM node:24-alpine AS ui
WORKDIR /build/core/ui
COPY core/ui/package.json core/ui/package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --ignore-scripts
COPY core/ui ./
RUN npm run build

FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /build
COPY . .
COPY --from=ui /build/core/ui/dist core/ui/dist
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp -q package -DskipTests -pl '!book/jena,!tools/measure'
# One folder for the program, and in it one folder for each component
RUN mkdir -p /app/components && cp core/server/target/cimnemom-core-server-*-app.jar /app/server.jar \
  && for component in components/*/; do mkdir "/app/$component" && cp "$component"target/*.jar "/app/$component"; done

FROM eclipse-temurin:25-jre-alpine
RUN addgroup -S -g 10001 app && adduser -S -u 10001 -G app app && install -d -o app -g app /app/data
COPY --from=build /app /app
WORKDIR /app
USER 10001:10001
EXPOSE 8080
HEALTHCHECK --interval=5s --timeout=3s --start-period=60s --start-interval=1s CMD ["wget", "-q", "-O", "/dev/null", "http://127.0.0.1:8080/api/me"]
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-XX:+ExitOnOutOfMemoryError", "--enable-native-access=ALL-UNNAMED", "-jar", "server.jar"]
