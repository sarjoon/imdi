# POSIX shell utilities

Every PowerShell utility has a shell equivalent. Invoke them with `sh` so no executable-bit setup is required after a Windows checkout. Keep `.sh` files with LF line endings. Application execution requires an approved JDK 17; mapping utilities and standalone core checks require JDK 11 or later.

| Task | Shell script |
| --- | --- |
| Launch the Spring Batch application from Control-M | `scripts/run-imdi.sh` |
| Run standalone transformation, file and lookup checks | `scripts/check-transformation-core.sh` |
| Import workbook rules and supporting lookups | `tools/import-bloomberg-mapping.sh` |
| Export lookup values to editable CSV | `tools/export-lookup-csv.sh` |

## Application launcher

```sh
export JAVA_HOME=/opt/jdk-17
sh scripts/run-imdi.sh --spring.config.additional-location=file:./config/application-file-output.yml --job=load-response --feed=equity-price-eu --businessDate=2024-02-02 --input=/data/bloomberg/response.out
```

The launcher changes to the project directory, forwards arguments unchanged and returns the Java process exit code. It uses JAVA_HOME/bin/java when configured, otherwise java on PATH. Database credentials are supplied through the existing IMDI_DB_URL, IMDI_DB_USER and IMDI_DB_PASSWORD environment variables.

## Mapping utilities

These shell tools use `tools/MappingTools.java` in Java source-file mode. They require a JDK and the same SnakeYAML 2.4 library used by the application; Python and PowerShell are not required. Set YAML_JAR to an absolute JAR path supplied with the deployment/build dependencies. A Maven installation may already have it under `$HOME/.m2/repository/org/yaml/snakeyaml/2.4/`.

```sh
export JAVA_HOME=/opt/jdk-17
export YAML_JAR=/opt/imdi/lib/snakeyaml-2.4.jar
sh tools/import-bloomberg-mapping.sh '/data/Bloomberg Field Mapping.xlsx' /data/catalog-new.json
sh tools/export-lookup-csv.sh /data/catalog-new.json /data/lookups-new.csv
```

The importer defaults to MAIN_TBL and resolves supporting worksheet names through workbook relationships. Cached cell values are read without executing Excel formulas. Existing rule classification is retained. The optional third argument `--first-sheet` exists only to reproduce the older hidden Main snapshot for existing regression fixtures; use MAIN_TBL for current mapping maintenance.

The exporter's arguments are optional: defaults are the project catalog.json and config/lookups.csv. Export to a new file before replacing operator-maintained lookup values. Both tools write UTF-8 files and accept paths containing spaces. `--help` prints usage without requiring dependencies.

## Standalone checks

```sh
sh scripts/check-transformation-core.sh /opt/jdk-17 /opt/imdi/lib/snakeyaml-2.4.jar
```

The check script compiles the framework-independent Java core with --release 11 and runs all three check suites. Shell syntax, utility execution and the checks have been exercised using Git Bash on Windows; production Unix deployment should also run the checks with its approved JDK. The full Spring application tests still require an approved JDK 17.
