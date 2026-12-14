# Workbook transformation coverage

Source: Bloomberg Field Mapping.xlsx, SHA-256 `B9B20DBF15C7C6CC60A6F1646CD8BCC7AAC3088666CC2E414DF3DEE5AF8B8284`. Snapshot values are imported from MAIN_TBL, A.1 Lookuptable and A.2 FieldDefinitionFormat; cached source values are retained without recalculating Excel formulas.

779 rows: 646 mapped output fields, 43 helpers, 75 omitted/discarded fields, 15 unresolved rows. All 107 datasets appear in the eight feed manifests; 98 are enabled and nine are explicitly disabled due to unresolved definitions.

## Unresolved source rows

| MAIN_TBL row | Dataset | Field | Problem |
| --- | --- | --- | --- |
| 86 | BondBasic/Interest_Schedule | dummybulk | entity=TBD, attribute=TBD, rule=TBD - Unresolved Format |
| 87 | BondBasic/Interest_Schedule | totesttyp | entity=TBD, attribute=TBD, rule=TBD - Unresolved Format |
| 88 | BondBasic/Interest_Schedule | dummyDate1 | entity=TBD, attribute=TBD, rule=TBD - Unresolved Format |
| 89 | BondBasic/Interest_Schedule | dummyDate2 | entity=TBD, attribute=TBD, rule=TBD - Unresolved Format |
| 90 | BondBasic/Interest_Schedule | dummyDate | entity=TBD, attribute=TBD, rule=TBD - Unresolved Format |
| 91 | BondBasic/Interest_Schedule | scheduledDate | entity=TBD, attribute=TBD, rule=TBD - Unresolved Format |
| 92 | BondBasic/Interest_Schedule | interestRate | entity=TBD, attribute=TBD, rule=TBD - Unresolved Format |
| 295 | BondRating/Rating_Moody_LT | identifier | entity=instr_id.code, attribute=instr_id.code, rule=instrument code |
| 503 | FndShIssuer/Issuer | identifier | entity=#N/A, attribute=instr.code, rule=NA |
| 537 | FndShSector/Sector_Attrib_Group | identifier | entity=#N/A, attribute=instr.code, rule=NA |
| 541 | FndShSector/Sector_Attrib_Sector | identifier | entity=#N/A, attribute=instr.code, rule=NA |
| 735 | StockIssuer/Issuer | identifier | entity=#N/A, attribute=instr.code, rule=NA |
| 769 | StockSector/Sector_Atr_Grp_Lv2 | identifier | entity=#N/A, attribute=instr.code, rule=NA |
| 773 | StockSector/Sector_Attrib_Group | identifier | entity=#N/A, attribute=instr.code, rule=NA |
| 777 | StockSector/Sector_Attrib_Sector | identifier | entity=#N/A, attribute=instr.code, rule=NA |

## Defined behavior and limits

- F0/F1/F2/F13/F14/F15/F20/F22 cover every format used by resolved workbook rows. Keyword dependencies are evaluated lazily; discarded targets are not written. F3, split ratios F6 and numeric/100 F9 are also implemented from the format definitions.
- F20 uses the captured processingDate (default: launch date in imdi.time-zone, Asia/Singapore). This is separate from the market businessDate and is retained from the prior execution during a manual restart. Null marker policy is explicit feed configuration. Lookup keys are case-sensitive, preserving distinct Option/OPTION values. Missing source fields, unknown codes and malformed dates/numbers fail the load with workbook row context.
- Bulk F15 expands two-dimensional Bloomberg ;2;rows;columns;type;value sequences into separate output records. Date/numeric conversion and 1-based bulk column selection follow the workbook. Empty configured-null bulk values produce no event rows. Other bulk encodings are rejected.
- Floating_Condition maps both spreadRate and interestRate to interest_rate_p. Both named fields are retained; the ambiguous interest_rate_p alias is omitted when their values differ. Deployment INSERT SQL must explicitly choose the appropriate named value.
- Generated output manifests use a configurable JSON staging adapter to preserve all transformed values. They do not infer unknown physical TAP table layouts. Replace each output INSERT with actual target SQL, binding typed field names or unambiguous attribute aliases.
- Included legacy response samples have inconsistent headers/data: Bonds Price 24 vs 8 fields, Bonds Static 84 vs 61, Funds Price 30 vs 8, Funds Static 28 vs 23. Samples also contain nonzero Bloomberg return codes. Strict parser rejection is intentional; no column shifting or silent record skipping is performed. Correct full response samples are needed for final end-to-end acceptance.
- The older functional attachment lists regional Index/Rate files, while module v3.5 specifies 20 files with unregionalized Index/Rate requests. Existing 20-feed configuration follows v3.5; routing remains configurable.

## Reimport

Run `powershell -File tools/import-bloomberg-mapping.ps1 -Workbook <path-to-workbook>` from the project root. The importer records source row references and the workbook hash. Review the generated catalog and manifests together when adopting a changed mapping workbook.

## Other reference-only entries

The format reference also lists F7/F8/F12/F16/F18/F21 and ADDAVG, but no resolved MAIN_TBL row uses them. Their additional parameters or semantics are not fully specified here, so the engine rejects them rather than inventing behavior. The B2C Fields worksheet lists 11 extra attribute names without source-to-target rules; those names are not fabricated into the 779-row mapping catalog.

## Checks executed

The independent Java transformation/parser checks compiled and passed 130 assertions, covering all 98 fully specified datasets. Configuration validation parsed 14 YAML files, checked 174 resource references and verified all 20 feeds plus all 107 output routes. Full Spring integration tests remain unexecuted because the installed Java 17 tools are blocked by Windows Application Control.
