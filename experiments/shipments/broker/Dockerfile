FROM apache/kafka:4.4.0
USER root
RUN apk upgrade --no-cache && apk add --no-cache 'brotli-libs>=1.2.1-r0'
USER appuser
