FROM oven/bun:1.5.0 AS bun
FROM node:24.24.0-bookworm-slim AS frontend
COPY --from=bun /usr/local/bin/bun /usr/local/bin/bun
RUN node --version && bun --version

FROM maven:3.10.2-eclipse-temurin-27 AS workspace
COPY --from=frontend /usr/local/ /usr/local/
RUN node --version && bun --version && mvn --version
