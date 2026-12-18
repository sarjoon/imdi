#!/usr/bin/env sh
set -eu
IMDI_HOME=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
if [ "${1:-}" = '--help' ]; then
    echo 'Usage: YAML_JAR=/path/snakeyaml.jar sh tools/import-bloomberg-mapping.sh workbook.xlsx [output.json] [--first-sheet]'
    echo 'Defaults to MAIN_TBL. --first-sheet is only for reproducing the legacy hidden Main snapshot.'
    exit 0
fi
if [ "$#" -lt 1 ] || [ "$#" -gt 3 ]; then echo 'Expected workbook, optional output and optional --first-sheet' >&2; exit 2; fi
WORKBOOK=$1
OUTPUT=${2:-$IMDI_HOME/src/main/resources/mappings/bloomberg/catalog.json}
if [ "$#" -eq 3 ]; then
    [ "$3" = '--first-sheet' ] || { echo 'Unknown option' >&2; exit 2; }
    exec sh "$IMDI_HOME/tools/run-mapping-tool.sh" import "$WORKBOOK" "$OUTPUT" --first-sheet
fi
exec sh "$IMDI_HOME/tools/run-mapping-tool.sh" import "$WORKBOOK" "$OUTPUT"
