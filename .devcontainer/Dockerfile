FROM oven/bun:1.4.5 AS bun
FROM node:24.24.0-bookworm-slim AS frontend
COPY --from=bun /usr/local/bin/bun /usr/local/bin/bun
RUN node --version && bun --version

FROM maven:3.9.11-eclipse-temurin-21 AS workspace
COPY --from=frontend /usr/local/ /usr/local/
RUN node --version && bun --version && mvn --version
