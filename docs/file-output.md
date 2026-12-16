# Local TAP import files

`FILE` transformation mode reads native Bloomberg responses, resolves existing instruments with a configurable SELECT, applies a snapshot of the first workbook worksheet (`Main`), and writes local `aaa_imp` input files. It does not run `aaa_imp`, send SFTP, or issue business INSERTs. Spring Batch still uses its metadata database.

Use `config/application-file-output.yml` with the existing Control-M launcher:

```powershell
.\scripts\run-imdi.ps1 --spring.config.additional-location=file:./config/application-file-output.yml --job=load-response --feed=equity-price-eu --businessDate=2024-02-02 --input=C:/input/equity-response.out
```

Configure database environment variables as before. Replace the source SELECT and instrument lookup templates with production SQL. The lookup's `instrument_code` alias must now contain the identifier accepted by the destination `instr` attribute (the samples show numeric identifiers). The program requires exactly one nonblank result for each response security. `generate-soi` continues to use the feed's configurable SELECT.

## Confirmed layouts and limits

The supplied stock Ask Price and Beta samples establish command structure, attribute order, semicolon separator, trailing separators and KEEP_DV placeholders. No MSG execution-log lines are generated. Numeric values preserve decimal precision; dates are serialized as dd/MM/yyyy as in the samples. The sample SET DATEFORMAT declaration is retained verbatim, despite using a different date notation from its DAT lines; importer compatibility must be confirmed in acceptance testing.

`mappings/bloomberg/files/equity-price.yml` contains one Ask Price output plus the first worksheet's ten StockChrono groups. Nine chronological groups are enabled. The dividend-yield group is disabled because it shares nature 24 with indicated gross yield; both cannot be enabled with the same destination-key. To select dividend yield instead, disable indicated gross yield and enable dividend yield. Its missing DIVIDEND_YIELD source produces KEEP_DV. This is an explicit configuration choice, not an assertion about production priority.

Main has no StockPrice group. The stock Ask Price layout explicitly reuses Main's BondPrice/Ask_Price source-field operations, consistent with the sample's PX_ASK, LAST_UPDATE_DT and exchange mapping. This adapter is visible in YAML and requires business acceptance. No Last Price or Low Price rule is inferred. Static and repeating schedules are not enabled in FILE mode until their physical layouts are supplied. The older MAIN_TBL catalog and WORKBOOK database mode remain available for compatibility; use the new FILE configuration for this replacement.

The first-sheet snapshot is `catalog-main.json`; its source hash, worksheet and row numbers are retained. Import it again with:

```powershell
.\tools\import-bloomberg-mapping.ps1 -Workbook 'C:\path\Bloomberg Field Mapping.xlsx' -FirstSheet -Output '.\src\main\resources\mappings\bloomberg\catalog-main.json'
```

Lookup values and format definitions are taken from their supporting workbook sheets; transformation rules come only from Main. The eight supplied Data_Fields files are under `mappings/bloomberg/Data_Fields`. A deployment may override the catalog, field-list and file-layout using file: resources.

## KEEP_DV and failures

- A required source absent from the applicable Data_Fields list produces KEEP_DV for the affected attribute, even if the response happens to include it.
- Blank or configured null-marker values serialize as KEEP_DV. Constants and processing dates continue to follow their rules.
- Conditional rules evaluate the selected branch only. OR may use a valid available fallback.
- A requested field missing from the response, malformed numeric/date, unknown lookup code, invalid instrument resolution, incomplete response or delimiter-containing value fails the run. These failures are not silently turned into KEEP_DV.
- File layouts currently support scalar field evaluation. Bulk fields require dataset expansion and a confirmed repeating-record layout; they are not supported by this scalar adapter.

## Publication and restart

Files are UTF-8 with LF line endings. `result-folder/{feed}-{date}/` is published by atomic directory rename only after the entire response has been parsed and writers closed. Consumers must ignore `.imdi-*` staging directories and read only published run directories. The filesystem must support atomic directory moves.

No existing output is overwritten. An identical retry is accepted (for restart after publication but before Batch metadata commit); a retry with differing files fails. Archive a completed run directory before an explicitly authorized replacement run. Processing dates remain stable under the existing Spring Batch restart handling. Output filenames are configurable per logical dataset; the sample's production timestamp/session naming convention has not been inferred.

## Verification

`scripts/check-transformation-core.ps1` runs the existing 130 checks and additional file checks with an approved JDK 11+ runtime. `FileResponseLoaderTest` covers sample price/Beta records, SELECT-only access, identical retry, conflicting output protection and no publication for truncated input. Run the complete Maven suite with an approved JDK 17 before deployment; Java 17 is currently blocked by Windows Application Control on this workstation.
