# Transformation coverage and deferred rules

Runtime uses MAIN_TBL only. The catalog contains 779 source rows in 107 groups. The generic core regression classification (646 mapped fields, 43 helpers, 75 omitted fields and 15 metadata/definition anomalies) is retained for diagnostics; it does not determine file columns. File output evaluates explicitly configured fields, including identifiers with incomplete TAP metadata.

## Accounting

Eight manifests cover all 107 catalog groups. 104 are enabled. Three are explicitly disabled:

| Dataset | Reason |
| --- | --- |
| BondBasic/Interest_Schedule | Rows 86-92 leave schedule format/targets unresolved. |
| BondChrono/Chrono_YieldToMat | Identical source YLD_YTM_MID and nature 26 duplicate Chrono_MatYield; emit one equivalent definition. |
| StockChrono/Chrono_DivYield | Shares nature 24 with Chrono_IndGrossYield, with a different source; retain the previously selected indicated-yield route pending precedence. |

The Floating_Condition interest rate uses FLT_CPN_HIST. add_margin_p stays KEEP_DV with a deferred explanation because BASIC_SPREAD destination/scaling is unresolved. The existing core transformation itself retains the workbook definitions; the file layout chooses explicitly rather than arbitrarily overwriting interest_rate_p.

Two disabled auxiliary routes preserve awareness of additional sample instrument sections (bond nature 9, stock nature 8) that have no dedicated MAIN_TBL classification/routing rule. Normal fixed-income, fund-share and stock sections are implemented; no auxiliary business classification has been guessed.

Bond minimum increment ud_incre_trade_qty_n and stock ud_curr_pair are not added to physical layouts because they are absent from the supplied ATT definitions. Repeated DISCARD columns and other KEEP_DV placeholders are maintained positionally. Output constants such as issuer flags and basic fund/stock natures follow the corresponding sample sections.

## Verification and boundaries

Standalone checks cover the existing generic operations plus full response-to-file execution across all eight families. Configured commands and positional attribute lists are compared with header fixtures extracted from all 18 supplied IMDI families. The two GTD operation-update logs are outside IMDI transformation scope. A missing BondPrice sample is handled using the same price/chronological physical schemas used elsewhere, explicitly documented for acceptance.

Synthetic native responses exercise valid source prices/dates, lookups, issuer/synonym values, escaped notes, call schedules, floating history and dividend bulk rows. The engine is tested for record metrics, grouping, deferred reports, publication, identical retries, conflicting existing output, malformed input and staging cleanup. These tests do not prove equivalence for historical sample values without their matching Bloomberg response inputs.

Final deployment requires real source/identifier SELECTs, an approved JDK 17 for the Spring application/Maven tests, a prepared Spring Batch metadata schema, and golden response/output acceptance pairs. None of these are fabricated by the application.
