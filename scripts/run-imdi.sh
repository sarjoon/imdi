#!/usr/bin/env sh
set -eu
IMDI_HOME=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
cd "$IMDI_HOME"
JAVA_CMD=java
if [ -n "${JAVA_HOME:-}" ]; then JAVA_CMD="$JAVA_HOME/bin/java"; fi
exec "$JAVA_CMD" -jar "$IMDI_HOME/target/imdi.jar" "$@"
