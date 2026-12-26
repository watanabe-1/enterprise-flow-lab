#!/bin/sh
set -eu
mvn -B -ntp compile dependency:build-classpath -Dmdep.outputFile=target/cp
for phase in interrupt resume
do
  java -Xmx1200m --add-opens=java.base/java.util=ALL-UNNAMED --add-opens=java.base/java.lang=ALL-UNNAMED \
    -cp "target/classes:$(cat target/cp)" lab.Comparison "$phase"
done
