#!/bin/sh
# Starts Stopař from the source tree with an installed Java 8 or newer (no installer, no packaging).
set -e
cd "$(dirname "$0")"
find_jar() {
  for jar in stopar-app/target/stopar-app-*-standalone.jar; do
    [ -f "$jar" ] && echo "$jar" && return
  done
}
APP_JAR=$(find_jar)
if [ -z "$APP_JAR" ]; then
  ./mvnw -B -q -DskipTests package
  APP_JAR=$(find_jar)
fi
# The parallel collector is what Java 8 already uses; newer Java defaults to G1, which costs a search
# 5-20 % more. Every Java from 8 on knows the option.
exec java -XX:+UseParallelGC -Dfile.encoding=UTF-8 -jar "$APP_JAR" "$@"
