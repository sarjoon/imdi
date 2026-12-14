#!/usr/bin/env sh
set -eu
IMDI_HOME=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
cd "$IMDI_HOME"
exec java -jar "$IMDI_HOME/target/imdi.jar" "$@"
