# IMDI PBI Batch

Spring Batch application launched by Control-M. It selects securities from a database, reads local Bloomberg responses, applies workbook rules and writes local TAP import files. Java 17 is required. Database access for business processing is SELECT-only; Spring Batch maintains its own job metadata. No SFTP or IBM ITX is used.

## Configuration

Lookup values are maintained in external `config/lookups.csv`, selected by `imdi.lookup-csv` in the example configurations. Edits take effect on the next response-processing run without rebuilding the JAR. See [lookup maintenance and validation](docs/lookup-maintenance.md).

`config/application-example.yml` retains all 20 source feeds. The three regional equity-price feeds include confirmed file layouts; other feeds require a file-layout before response loading. `config/application-file-output.yml` is a smaller example containing only those three equity-price feeds. Replace the source and instrument lookup SELECT templates with production queries. Supply `IMDI_DB_URL`, `IMDI_DB_USER` and `IMDI_DB_PASSWORD` through the deployment environment. Install the standard Spring Batch metadata schema before production use; automatic schema initialization is disabled.

Each feed configures product, data-type, market, source SELECT, instrument lookup SELECT, catalog, Data_Fields list, output layout, null markers and local folders. There is one output path: transformed local files. No transformation-mode setting is required.

- `src/main/resources/sql/source/`: configurable selection and identifier lookup templates.
- `src/main/resources/mappings/bloomberg/catalog-main.json`: first-sheet Main rule snapshot used by default.
- `src/main/resources/mappings/bloomberg/catalog.json`: full MAIN_TBL reference catalog used by transformation regression checks.
- `src/main/resources/mappings/bloomberg/Data_Fields/`: eight Bloomberg field-request lists.
- `src/main/resources/mappings/bloomberg/files/`: physical output layouts, attribute order, constants and dataset selection.
- `scripts/run-imdi.ps1` and `scripts/run-imdi.sh`: Control-M launchers.

## Run

POSIX shell equivalents are available for all PowerShell utilities. See [shell scripts and prerequisites](docs/shell-scripts.md).

```powershell
.\scripts\run-imdi.ps1 --spring.config.additional-location=file:./config/application-example.yml --job=generate-soi --feed=equity-price-eu --businessDate=2024-02-02
.\scripts\run-imdi.ps1 --spring.config.additional-location=file:./config/application-example.yml --job=load-response --feed=equity-price-eu --businessDate=2024-02-02 --input=C:/input/equity-response.out
```

SOI files are generated from each feed's source query. The response lookup must return exactly one `instrument_code` containing the destination identifier accepted by `instr`. Output files are published under `result-folder/{feed}-{date}/` after the entire response succeeds. Existing differing output is never overwritten; identical restart output is accepted.

See [file output behavior and current layout limits](docs/file-output.md). Only the sample-based stock Ask Price and nine chronological outputs are enabled. Additional static, price or repeating-record layouts require their file contracts. Unsupported layouts are not inferred.

## Verification

```powershell
.\scripts\check-transformation-core.ps1 -JdkHome '<approved-jdk-home>' -YamlJar '<snakeyaml-jar>'
mvn test
```

The core check script can run on an approved JDK 11+; the complete Maven application and integration tests require JDK 17. Tests cover source-file generation, transformed file records, KEEP_DV behavior, failed-run cleanup and restart handling. See [transformation coverage](docs/transformation-coverage.md).
