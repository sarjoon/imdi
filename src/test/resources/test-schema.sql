-- Source and identifier fixtures only. Spring Batch owns its separate metadata schema.
CREATE TABLE IF NOT EXISTS imdi_demo_source (
  identifier_type VARCHAR(20), identifier VARCHAR(100) PRIMARY KEY,
  product VARCHAR(30), market VARCHAR(10), active INTEGER
);
MERGE INTO imdi_demo_source KEY(identifier)
VALUES ('ISIN', 'SG7N95936343', 'Bonds', 'US', 1);
CREATE TABLE IF NOT EXISTS imdi_test_synonym (
  identifier VARCHAR(100) PRIMARY KEY, instrument_code VARCHAR(100) NOT NULL
);
MERGE INTO imdi_test_synonym KEY(identifier) VALUES ('SG7N95936343', '675022');
