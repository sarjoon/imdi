-- Illustrative schema only; replace with real TAP SQL.
SELECT identifier_type, identifier FROM imdi_source_bonds WHERE market = :market AND active = 1 ORDER BY identifier_type, identifier
