FROM maven:3.10.3-eclipse-temurin-21-noble AS jar
WORKDIR /build
COPY backend/pom.xml .
COPY backend/src/main src/main
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp -Dmaven.test.skip=true package

FROM maven:3.10.3-eclipse-temurin-21-noble AS backend
RUN apt-get update && DEBIAN_FRONTEND=noninteractive apt-get -y upgrade && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=jar /build/target/*.jar app.jar
USER 10001:10001
ENTRYPOINT ["java", "-jar", "app.jar"]

FROM oven/bun:1.5.0-alpine AS bun
FROM node:24.24.0-alpine3.25 AS web
COPY --from=bun /usr/local/bin/bun /usr/local/bin/bun
ENV NEXT_TELEMETRY_DISABLED=1
WORKDIR /app
COPY frontend/package.json frontend/bun.lock ./
RUN bun install --frozen-lockfile
COPY frontend/app app
COPY frontend/tsconfig.json .
RUN bun run typecheck && bun run build

FROM node:24.24.0-alpine3.25 AS frontend
RUN apk upgrade --no-cache
ENV NEXT_TELEMETRY_DISABLED=1 NODE_ENV=production
WORKDIR /app
COPY --from=web /app/node_modules node_modules
COPY --from=web --chown=1000:1000 /app/.next .next
COPY --from=web /app/package.json .
USER 1000:1000
CMD ["node", "node_modules/next/dist/bin/next", "start", "-H", "0.0.0.0"]
