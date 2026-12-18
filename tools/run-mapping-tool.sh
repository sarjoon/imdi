#!/usr/bin/env sh
set -eu
TOOLS_HOME=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
JAVA_CMD=java
if [ -n "${JAVA_HOME:-}" ]; then JAVA_CMD="$JAVA_HOME/bin/java"; fi
if [ -z "${YAML_JAR:-}" ] || [ ! -f "$YAML_JAR" ]; then
    echo 'Set YAML_JAR to the SnakeYAML 2.4 JAR path. A JDK 11+ is required.' >&2
    exit 2
fi
exec "$JAVA_CMD" -cp "$YAML_JAR" "$TOOLS_HOME/MappingTools.java" "$@"
