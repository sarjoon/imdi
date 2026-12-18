# Maintaining lookup values without rebuilding

The deployment examples use an external UTF-8 CSV, `config/lookups.csv`, seeded with all 4,707 entries from the workbook lookup snapshot (36 lookup tables). It is read once at the beginning of every response-processing run and retained as an immutable snapshot for that run. An operator can edit the CSV; the next batch execution picks up the change without recompiling or rebuilding the JAR. A currently running job keeps its original snapshot.

```yaml
imdi:
  lookup-csv: file:./config/lookups.csv
```

The launch scripts run from the IMDI project directory, so this relative path points at its config folder. In deployment, an absolute location can be used, for example `file:C:/imdi/config/lookups.csv`. `classpath:` resources are also supported, but external files allow independent maintenance.

The file has exactly three columns; column order may vary:

```csv
table,input,output
BBExchange,SP,XSES
BBExchange,US,XNYS
```

Edit only the desired output value, retaining the table and input key. Save the file as UTF-8. Use a text editor or preserve identifiers as text when using a spreadsheet editor: keys such as `001` must retain leading zeros. Case and whitespace are significant; `Option` and `OPTION` are separate workbook lookup keys. CSV quoting supports commas, escaped double quotes and multiline values.

An optional per-feed `lookup-csv` setting overrides the global setting. Each configured CSV is a complete replacement for the embedded lookup collection, not a partial overlay. Start from the supplied full file; deleting an entry removes it. An unknown code fails transformation instead of silently using an embedded value. If neither global nor per-feed lookup-csv is set, the catalog's embedded snapshot is used.

Missing/unreadable files, malformed UTF-8 or quoting, missing/extra header columns, wrong row widths, empty values and conflicting duplicate `(table,input)` keys fail the run. Identical duplicates are allowed because they also occur in the source snapshot. Blank lines are ignored. No result files are published when validation fails.

Save changes completely before launching a batch; replacing the CSV by rename is preferable to editing it while a job starts. Existing differing result files are not overwritten on restart. If lookups are edited after a failed execution, its retry uses the newly loaded CSV and may need an explicitly managed replacement output run.

## Refreshing from a mapping catalog

The export utility extracts all lookup entries from a catalog without changing Java source:

```powershell
.\tools\export-lookup-csv.ps1 -Catalog .\src\main\resources\mappings\bloomberg\catalog.json -Output .\config\lookups-new.csv
```

Export to a separate file, compare it with the maintained file and reconcile operator changes before replacing the active CSV. With no arguments, the utility writes config/lookups.csv and replaces its contents with the catalog snapshot.

This lookup CSV changes code translations only. Transformation rules and file layouts remain in their configured resources. TAP instrument identifier resolution still uses its separate SELECT query.

Run `scripts/check-transformation-core.ps1` for standalone lookup and transformation checks; run `mvn test` with an approved JDK 17 for Spring integration coverage.
