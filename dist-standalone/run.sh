#!/bin/sh
# EasyBuggy Boot - standalone launcher (Linux)
# Runs ROOT.war with the bundled Java 8 JRE. No system Java installation required.
cd "$(dirname "$0")" || exit 1
mkdir -p logs data

HTTPS_PORT="${HTTPS_PORT:-8443}"
HTTP_PORT="${HTTP_PORT:-8080}"

echo "Starting EasyBuggy Boot (standalone, embedded Derby)..."
echo "  Open:  https://localhost:${HTTPS_PORT}/   (self-signed cert: accept the browser warning)"
echo "  Stop:  press Ctrl+C"
echo

exec ./jre/bin/java \
  -XX:MaxMetaspaceSize=128m -XX:CompressedClassSpaceSize=16m \
  -Xmx256m -XX:MaxDirectMemorySize=90m -XX:+UseParallelGC \
  -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=logs/ \
  -Dderby.stream.error.file=logs/derby.log \
  -Dport="${HTTPS_PORT}" -Dhttp.port="${HTTP_PORT}" \
  -ea \
  -jar ROOT.war
