# IMDI PBI Batch

Spring Batch application launched by Control-M. It selects securities from a database, reads local Bloomberg responses, applies MAIN_TBL rules and generates local TAP import files. Business database access is SELECT-only; Spring Batch maintains job metadata. No SFTP, ITX or business INSERT writer is involved.

## Configuration

`config/application-example.yml` contains all 20 source/response feeds. Every feed selects a packaged file layout from one of eight product/data families. `config/application-file-output.yml` is a smaller three-market equity example. Runtime uses `mappings/bloomberg/catalog.json`, extracted from MAIN_TBL. The earlier hidden Main catalog is no longer a runtime resource.

Replace the source SELECT and instrument lookup templates with production queries and provide IMDI_DB_URL, IMDI_DB_USER and IMDI_DB_PASSWORD. The lookup must return exactly one instrument_code containing the identifier accepted by the configured output reference fields. Configure it per feed where static and price files use different instrument references.

Lookup values are maintained in external `config/lookups.csv`; edits take effect on the next response-processing run without rebuilding. See [lookup maintenance](docs/lookup-maintenance.md).

- `src/main/resources/sql/source/`: configurable source/identifier SELECT templates.
- `src/main/resources/mappings/bloomberg/catalog.json`: MAIN_TBL rules and workbook source references.
- `src/main/resources/mappings/bloomberg/Data_Fields/`: the eight requested Bloomberg field lists.
- `src/main/resources/mappings/bloomberg/files/`: positional output columns, commands, grouping, constants and explicit deferrals.
- `scripts/run-imdi.ps1` and `.sh`: Control-M launchers.

## Run

```sh
sh scripts/run-imdi.sh --spring.config.additional-location=file:./config/application-example.yml --job=generate-soi --feed=equity-price-eu --businessDate=2024-02-02
sh scripts/run-imdi.sh --spring.config.additional-location=file:./config/application-example.yml --job=load-response --feed=equity-price-eu --businessDate=2024-02-02 --input=/data/response.out
```

POSIX and PowerShell utility usage is covered in [shell scripts](docs/shell-scripts.md). The application requires an approved JDK 17. Standalone transformation/file checks run on JDK 11+.

## Output coverage

All 107 MAIN_TBL groups are explicitly accounted for: 104 enabled and three deferred. The writer supports multi-section files, compound commands, dotted attributes, repeated DISCARD columns, UTF-8 notes and repeating schedules/events. The new manifests use all 18 supplied IMDI output families. BondPrice uses the shared price/chronological schema because no separate BondPrice sample was supplied.

Unresolved schedule rules, the conflicting stock yield rule and the duplicate bond yield rule are deferred explicitly. Floating spread is held as KEEP_DV until its destination/scaling is decided. Two auxiliary sample instrument sections without MAIN_TBL definitions are also deferred. A DEFERRED.txt accompanies affected run outputs. These cases do not block the supported mappings and are not silently treated as completed.

See [file output details](docs/file-output.md), [coverage and deferrals](docs/transformation-coverage.md), and the [deployment checklist](docs/deployment.md).

## Verification

```sh
sh scripts/check-transformation-core.sh /opt/jdk-17 /opt/imdi/lib/snakeyaml-2.4.jar
mvn test
```

The standalone suite exercises complete file-engine runs across all eight families with synthetic native Bloomberg responses and verifies the configured commands and columns against schema fixtures extracted from the supplied output logs. It covers bulk expansion, KEEP_DV, grouping, escaping, metrics, identical retries, conflict protection and cleanup after truncated input. Matching real response/expected-output pairs are still required for final value-by-value acceptance. Full Spring tests require an approved JDK 17.
