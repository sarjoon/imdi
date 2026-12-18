#!/usr/bin/env sh
set -eu
IMDI_HOME=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
if [ "${1:-}" = '--help' ]; then
    echo 'Usage: sh scripts/check-transformation-core.sh JDK_HOME YAML_JAR'
    exit 0
fi
if [ "$#" -ne 2 ]; then echo 'Expected JDK home and SnakeYAML JAR paths' >&2; exit 2; fi
[ -f "$2" ] || { echo 'SnakeYAML JAR not found' >&2; exit 2; }
JDK_HOME=$(CDPATH= cd -- "$1" && pwd)
YAML_SOURCE=$(CDPATH= cd -- "$(dirname -- "$2")" && pwd)/$(basename -- "$2")
CHECK_HOME="$IMDI_HOME/work/core-checks"
mkdir -p "$CHECK_HOME/classes"
if [ "$YAML_SOURCE" != "$CHECK_HOME/snakeyaml.jar" ]; then cp "$YAML_SOURCE" "$CHECK_HOME/snakeyaml.jar"; fi
CP_SEPARATOR=:
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) CP_SEPARATOR=';' ;; esac
# Build a quoted positional argument list so paths containing spaces remain intact.
set -- "$IMDI_HOME"/src/main/java/com/pbi/imdi/transform/*.java \
    "$IMDI_HOME/src/main/java/com/pbi/imdi/BloombergParser.java" \
    "$IMDI_HOME/src/test/java/com/pbi/imdi/transform/TransformationChecks.java" \
    "$IMDI_HOME/src/test/java/com/pbi/imdi/transform/FileOutputChecks.java" \
    "$IMDI_HOME/src/test/java/com/pbi/imdi/transform/LookupCsvChecks.java" \
    "$IMDI_HOME/src/test/java/com/pbi/imdi/transform/FullFileChecks.java"
"$JDK_HOME/bin/javac" --release 11 -cp "$CHECK_HOME/snakeyaml.jar" -d "$CHECK_HOME/classes" "$@"
CP="$CHECK_HOME/snakeyaml.jar$CP_SEPARATOR$CHECK_HOME/classes"
case "$(uname -s)" in
    MINGW*|MSYS*|CYGWIN*) CP="$(cygpath -w "$CHECK_HOME/snakeyaml.jar");$(cygpath -w "$CHECK_HOME/classes")" ;;
esac
"$JDK_HOME/bin/java" -cp "$CP" com.pbi.imdi.transform.TransformationChecks "$IMDI_HOME/src/main/resources/mappings/bloomberg/catalog.json"
"$JDK_HOME/bin/java" -cp "$CP" com.pbi.imdi.transform.FileOutputChecks "$IMDI_HOME/src/main/resources/mappings/bloomberg/catalog.json"
"$JDK_HOME/bin/java" -cp "$CP" com.pbi.imdi.transform.LookupCsvChecks "$IMDI_HOME/src/main/resources/mappings/bloomberg/catalog.json" "$IMDI_HOME/config/lookups.csv"

"$JDK_HOME/bin/java" -cp "$CP" com.pbi.imdi.transform.FullFileChecks "$IMDI_HOME"
