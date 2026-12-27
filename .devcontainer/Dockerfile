FROM oven/bun:1.5.0-alpine AS bun
FROM node:24.24.0-alpine3.25 AS frontend
COPY --from=bun /usr/local/bin/bun /usr/local/bin/bun
RUN apk upgrade --no-cache && node --version && bun --version \
    && mkdir -p /workspace/frontend/node_modules && chown -R node:node /workspace/frontend
USER node

FROM maven:3.10.3-eclipse-temurin-21-noble AS backend
RUN apt-get update && DEBIAN_FRONTEND=noninteractive apt-get -y upgrade && rm -rf /var/lib/apt/lists/*
RUN install -d -o ubuntu -g ubuntu /home/ubuntu/.m2 /workspace/backend /workspace/backend/target
ENV MAVEN_CONFIG=/home/ubuntu/.m2 HOME=/home/ubuntu
USER 1000:1000

FROM node:24.24.0-bookworm-slim AS node-tools
FROM oven/bun:1.5.0 AS bun-tools
FROM maven:3.10.3-eclipse-temurin-21-noble AS workspace
RUN apt-get update && DEBIAN_FRONTEND=noninteractive apt-get -y upgrade && rm -rf /var/lib/apt/lists/*
COPY --from=node-tools /usr/local/ /usr/local/
COPY --from=bun-tools /usr/local/bin/bun /usr/local/bin/bun
RUN node --version && bun --version && mvn --version
