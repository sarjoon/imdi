# File output replacement

Use `config/application-file-output.yml` for the sample-based local-file implementation. See [file output configuration, supported layouts and verification](docs/file-output.md). This mode uses database SELECTs for source/identifier lookup and writes TAP import files instead of business INSERTs. The older database-mode configuration described below is retained for compatibility.

# IMDI PBI Batch

Spring Batch application for Control-M, with local TAP import-file output and configurable database SELECT lookups. Legacy database INSERT mode remains available. Java 17 is required for the application. No SFTP or IBM ITX is used.

## Runtime layout

- `src/main/resources/sql/source/`: source SELECT and existing-instrument lookup templates.
- `src/main/resources/sql/insert/`: target INSERT adapter templates.
- `src/main/resources/sql/schema/`: optional Oracle staging DDL, applied during deployment only.
- `src/main/resources/mappings/bloomberg/catalog.json`: imported workbook rules and lookups, including original row references and workbook hash.
- `src/main/resources/mappings/bloomberg/feeds/`: eight output manifests, shared by regional feeds where appropriate.
- `config/application-example.yml`: all 20 daily feed definitions.
- `src/test/resources/`: sample SQL, sample schema, synthetic responses and test-only configuration. Runtime SQL is not stored under a demo folder.

The actual TAP source/target schema has not been supplied. Source SQL templates therefore use clearly named placeholder tables. SELECTs, instrument lookup and each output's INSERT(s) can all be replaced with external SQL resources without changing Java code.

## Implemented transformation

The engine imports all 779 MAIN_TBL rows and 4,707 lookup entries from Appendix D. It evaluates the 98 datasets with fully specified output mappings and explicitly disables nine datasets with unresolved source definitions. See `docs/transformation-coverage.md` for the exact rows and exceptions.

Implemented workbook operations include character/date/numeric conversions, constants, exact code lookups, lazy OR fallback, conditional IF, CONCAT, processing-date defaults and F15 bulk expansion. Split numeric ratios and numeric/100 are also supported from the format definitions. Missing source fields, unknown lookup codes, invalid numeric/date values and malformed bulk fields fail with workbook row context. Fields marked as discarded or not used are not written. Helpers are evaluated only when needed by output fields.

For every successful Bloomberg response row, a configured database lookup must return exactly one existing instrument code. Unmatched or ambiguous instruments fail the load; the program does not create new instruments. The resolved code is used for the workbook's instrument identifier fields.

A security can produce multiple price, time-series, schedule, rating, issuer, sector or static records. Outputs are identified by workbook `BatchCode/DataType`, for example `BondPrice/Ask_Price` or `BondEvents/Rdm_Event_Call`. F15 bulk fields produce one output record per bulk row. Empty bulk fields configured as null produce no events.

The default target adapter inserts each complete transformed output into `imdi_transformed_record`, retaining typed values as JSON. It is a staging adapter, not an inferred physical TAP schema. For direct TAP loading, replace the INSERT for each dataset with the real target INSERT(s). Every transformed field is also available as a typed JDBC parameter, so target SQL does not have to consume JSON.

## Configure a feed

```yaml
imdi:
  feeds:
    bonds-price-us:
      product: Bonds
      data-type: Price
      market: US
      transformation: WORKBOOK
      select-sql: file:./config/sql/bonds-select.sql
      instrument-lookup-sql: file:./config/sql/instrument-lookup.sql
      outputs-file: classpath:mappings/bloomberg/feeds/bonds-price.yml
      null-values: ["", "N.A.", "NA"]
      outbound: ./work/outbound/bonds/us
      inbound: ./work/inbound/bonds/us
```

Source SELECTs must return `identifier_type` (`ISIN` or `TICKER`) and `identifier`. Put source table joins, eligibility and market selection in each SELECT, with stable ordering. Available query parameters are `:feed`, `:product`, `:dataType`, `:market`, `:businessDate` and `:processingDate` (both dates are JDBC DATE). Instrument lookup receives these plus `:identifier` (the raw Bloomberg response identifier), and must return `instrument_code`.

SQL accepts inline text, `classpath:` or `file:` resources. Catalogs, output manifests and direct mapping YAML accept `classpath:` or `file:` resources. Relative filesystem paths resolve from the process working directory; launcher scripts set this to the project root. Use absolute external paths in deployment when appropriate. All feeds currently use the configured application datasource and credentials.

To customize outputs, copy a packaged output manifest to a deployment directory and point `outputs-file` at its `file:` location. Each entry can have its own INSERT or ordered list of INSERTs:

```yaml
outputs:
  - dataset: BondPrice/Ask_Price
    insert-sqls:
      - file:./config/sql/ask-price-insert.sql
      - file:./config/sql/price-audit-insert.sql
  - dataset: BondBasic/Interest_Schedule
    enabled: false
    reason: "MAIN_TBL rows 86-92 leave schedule formats unresolved"
```

Configure `insert-sql` or `insert-sqls`, never both. Configure `outputs-file` or an inline `outputs` list, never both. Disabling an output requires a reason, which is logged. Enabling a dataset with unresolved workbook rows fails before response processing. Configure only datasets actually provided by that response's agreed schema; missing requested source fields are not silently invented.

Target INSERT parameters include the job parameters, `:instrumentCode`, `:dataset`, zero-based `:recordIndex`, `:payload`, and the transformed workbook field names with punctuation replaced by underscores (`:quotationDate`, `:value`, `:notepad_note`). Unambiguous target attribute aliases are also supplied (`:quote_n`, `:quote_d`, `:market_third`, `:instr_id_code`). Parameter values are bound through JDBC, never interpolated into SQL. `recordIndex` identifies repeated bulk records within one security/dataset.

Where two workbook fields target the same attribute but have different values (notably Floating_Condition spreadRate/interestRate), the ambiguous alias is omitted. Bind explicit field names in SQL rather than assuming one overwrites the other.

All INSERT statements and all output datasets for a response file share one transaction. Any later parsing, lookup, transformation or insert failure rolls back earlier writes from that file. `imdi.batch-size` controls JDBC buffering, not commit frequency. No automatic retry or skipping is configured.

## Dates, nulls and filenames

F20 current-date defaults use `processingDate`, captured at launch in `imdi.time-zone` (default `Asia/Singapore`). This differs from the requested market `businessDate`. Manual restarts reuse the processing date stored with the previous execution, even if restarted after midnight. Control-M may explicitly supply `--processingDate=yyyy-MM-dd` on first launch; it cannot change that date on restart.

Blank values are null for workbook fallback/conversion logic. Other null markers are feed configuration and match trimmed values exactly, case-sensitively. The 20-feed example includes legacy Bloomberg NA/ND/NS/unknown-field markers; review this policy for deployment. F0 accepts strict yyyyMMdd or yyyy-MM-dd input; JDBC dates and JSON output use ISO dates. Numeric values retain decimal precision.

Default request filename: `{product}_{dataType}{region}_SOI_{date}.csv`. Default response filename: `{product}_{dataType}{region}_{date}.out`. Tokens also include `{feed}`, `{market}` and `{businessDate}`. `{date}` is yyyyMMdd; `{businessDate}` is yyyy-MM-dd; `{region}` is `_US`/`_AP`/`_EU`, or empty for `NA`. Folders are configured separately. SOI publication uses an atomic rename after generation finishes.

## Build and Control-M

```powershell
mvn clean verify
./scripts/run-imdi.ps1 --spring.config.additional-location=file:./config/application-local.yml --job=generate-soi --feed=bonds-price-us --businessDate=2026-12-14
./scripts/run-imdi.ps1 --spring.config.additional-location=file:./config/application-local.yml --job=load-response --feed=bonds-price-us --businessDate=2026-12-14
```

Create deployment configuration from `config/application-example.yml` and replace source SQL/target adapters as needed. Supply `IMDI_DB_URL`, `IMDI_DB_USER`, `IMDI_DB_PASSWORD` through the execution environment; do not put credentials in command arguments or committed files. `IMDI_OUTBOUND` controls the default output folder, and `IMDI_TIME_ZONE` controls the processing timezone. Production schema initialization is disabled. Provision the database-specific Spring Batch metadata schema and any selected target tables during deployment.

On Linux, Control-M invokes `sh scripts/run-imdi.sh` with the same arguments. Required arguments are `--job=generate-soi|load-response`, `--feed=<id>` and `--businessDate=yyyy-MM-dd`. `--input=<local-file>` can override the configured inbound filename for a response load. Product, data type and market are owned by the feed; their former command-line overrides are rejected.

Exit code 0 means completed; nonzero means failure, invalid invocation or an already completed instance. Feed identity and input path are persisted job parameters. Failed jobs are manually restarted with the same arguments and stable configuration. A failed file restarts from the beginning after its transaction rolls back. Do not add timestamps or change feed aliases/input filenames to bypass completed-job protection. Production duplicate-file identity policy remains to be agreed.

## Verification

The framework-independent transformation core compiles and runs on Java 11 as well as Java 17. On this workstation it passed 130 checks, including synthetic execution of every one of the 98 fully specified datasets, explicit BVAL branch/date selection, exchange lookup, fallback, discarded fields, bulk expansion, malformed values and unresolved mappings. These are engine tests, not proof of production Bloomberg/TAP compatibility.

```powershell
./scripts/check-transformation-core.ps1 -JdkHome <approved-jdk-11-or-newer> -YamlJar <snakeyaml-jar>
```

Spring integration tests also cover instrument lookup, four transformed output rows from one security, whole-file rollback across outputs, independent feeds and restart tracking. Those tests and the complete Maven build have not run here because Windows Application Control blocks the installed Java 17 runtime/compiler.

The legacy Appendix B response samples have header/data field-count mismatches and nonzero security return codes. The parser rejects them explicitly rather than shifting columns. Correct production-contract response samples, actual database SQL and the unresolved workbook rows remain necessary for end-to-end acceptance. See the coverage document for exact details.

Reimport an updated mapping workbook with `powershell -File tools/import-bloomberg-mapping.ps1 -Workbook <path>`, then review the catalog and output manifests together. Workbook sources are never modified by the importer.
