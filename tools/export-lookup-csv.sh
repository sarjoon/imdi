#!/usr/bin/env sh
set -eu
IMDI_HOME=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
if [ "${1:-}" = '--help' ]; then
    echo 'Usage: YAML_JAR=/path/snakeyaml.jar sh tools/export-lookup-csv.sh [catalog.json] [output.csv]'
    exit 0
fi
if [ "$#" -gt 2 ]; then echo 'Expected at most catalog and output paths' >&2; exit 2; fi
exec sh "$IMDI_HOME/tools/run-mapping-tool.sh" export \
    "${1:-$IMDI_HOME/src/main/resources/mappings/bloomberg/catalog.json}" \
    "${2:-$IMDI_HOME/config/lookups.csv}"
