-- Deployment template: replace the table/columns with the real TAP synonym lookup.
-- Return exactly one existing instrument_code. No new instrument is created.
SELECT instrument_code FROM imdi_instrument_synonym
WHERE identifier = :identifier AND product = :product
