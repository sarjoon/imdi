SELECT identifier_type, identifier FROM imdi_demo_source
WHERE product = :product AND market = :market AND active = 1
ORDER BY identifier_type, identifier
