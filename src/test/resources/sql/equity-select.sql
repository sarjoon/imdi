SELECT 'TICKER' AS identifier_type, ticker AS identifier FROM imdi_demo_equity_source
WHERE location = :market AND enabled = 1 ORDER BY ticker
