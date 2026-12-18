# Local file transformation

The response loader uses MAIN_TBL rules from catalog.json. Java code evaluates source fields, constants, dates, numbers, lookups and OR/IF/CONCAT expressions. Explicit sample-derived file columns control output; TAP target metadata does not select columns or reject otherwise defined source rules. Columns containing only KEEP_DV are placeholders, not missing mappings. NULL_DV remains a separate explicit constant.

## Eight manifests and twenty feeds

| Manifest | Physical output families |
| --- | --- |
| bonds-static.yml | BondBasic, BondIssuer, BondRating, BondSector |
| bonds-price.yml | BondPrice, BondChrono, BondEvents |
| funds-static.yml | FndShBasic, FndShIssuer, FndShSector |
| funds-price.yml | FndShPrice, FndShChrono |
| equity-static.yml | StockBasic, StockIssuer, StockSector |
| equity-price.yml | StockPrice, StockChrono |
| index-price.yml | IndexPrice |
| rates-price.yml | RatePrice |

All regional feeds reference the appropriate manifest. Output filenames default to the family names, e.g. StockBasic.output. Names can be configured; the timestamp/session identifiers in the historical sample log names are not fabricated. All files are published in result-folder/{feed}-{date}/.

MAIN_TBL has 107 groups. Every group has an explicit manifest route: 104 enabled, three disabled with reasons. Two extra disabled routes describe the auxiliary nature-9 bond and nature-8 stock instrument sections present in samples but without their own MAIN_TBL definitions. These auxiliary sections are not inferred from the normal fixed-income/stock rules.

## Positional columns

A route defines dataset, filename, command and an ordered columns list. Each column defines attribute and exactly one of field or constant. Lists permit repeated DISCARD columns; dotted attributes and compound commands such as INSUPD synonym instrument are supported. Legacy attributes maps remain readable for existing deployment layouts.

Multiple logical datasets may share a filename. Records are spooled per dataset and assembled in configured order, grouping adjacent equal command/attribute signatures into one section. This keeps price types and chronological natures together while allowing static, synonym, notepad and dividend sections in the same file. Whole-file rows are not accumulated in memory.

Files contain SET/CMD/ATT/DAT content; historical MSG/SUC/ERR importer-log text is never copied. Dates use dd/MM/yyyy and numerics retain decimal precision without thousands separators. Numeric representation may differ from the sample's optional grouping or omitted leading zero while retaining the same numeric value. The sample SET DATEFORMAT declaration is retained. Both format choices require acceptance in the consuming environment.

The default suffix is three semicolons; notepad routes specify four, as observed. Name/note columns marked escape:true escape backslash and semicolon and flatten CR/LF to a space. This follows the sample's escaped semicolon convention and should be covered by consumer acceptance tests for free text. Other columns reject embedded record delimiters.

## Bulk records and missing values

Selected F15 columns decode Bloomberg two-dimensional bulk values and expand one record per bulk row. Call/put schedules, floating coupon history and stock dividend history are connected to file output. Bulk column formats and one-based positions come from MAIN_TBL.

empty-bulk is configurable as keep or skip. Supplied bulk routes use keep: absent/unrequested or configured-null bulk data produces one placeholder record, consistent with sample event records containing KEEP_DV. A populated valid bulk value produces its actual number of records. A requested field omitted from the response header, malformed bulk content, unknown lookup or malformed numeric/date fails the run.

A source absent from Data_Fields produces KEEP_DV for its affected column. Blank/configured-null values also serialize as KEEP_DV. An OR fallback may use an available alternative, and IF evaluates only its selected branch. Constants and processing dates do not require Bloomberg field-list entries.

## Deferrals

DEFERRED.txt is generated for configured disabled routes and columns carrying a deferred explanation. It records schedule definitions, duplicate/competing yields, the floating spread placeholder and the two auxiliary sample sections. See transformation-coverage.md. Output is deliberately partial for these named cases; their business rules are not invented.

## Publication and restart

The parser must finish successfully and all spool writers must close before files are assembled and the run directory is atomically renamed into place. Consumers must ignore .imdi-* staging directories. Failures remove staging content and publish no partial run. The filesystem must support atomic directory moves.

An identical restart after publication is accepted; different existing output is never overwritten. This handles a failure between filesystem publication and Spring Batch metadata commit. Processing dates remain stable through the existing job restart handling. Changed lookup/configuration values can cause a retry to differ; use an explicitly managed replacement run rather than overwriting output automatically.

## Maintenance

Layouts are explicit deployment-editable YAML. When adopting changed workbook rules or output samples, review the selected fields, constants and positional columns together. src/test/resources/fixtures/sample-schemas.json contains header-only fixtures extracted from the supplied sample logs; update and review those fixtures if the agreed output contract changes. Run the full file-engine suite after every layout change. No log record values are used as Bloomberg input data.
