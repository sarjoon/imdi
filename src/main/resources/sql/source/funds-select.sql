-- Illustrative schema only; replace with real TAP SQL.
SELECT 'ISIN' AS identifier_type, isin AS identifier FROM imdi_source_funds WHERE market = :market AND active = 1 ORDER BY isin
