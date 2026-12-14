-- Illustrative schema only; replace with real TAP SQL.
SELECT 'TICKER' AS identifier_type, ticker AS identifier FROM imdi_source_equity WHERE location = :market AND active = 1 ORDER BY ticker
