CREATE TABLE IF NOT EXISTS imdi_demo_source (
  identifier_type VARCHAR(20), identifier VARCHAR(100) PRIMARY KEY,
  product VARCHAR(30), market VARCHAR(10), active INTEGER
);
CREATE TABLE IF NOT EXISTS imdi_demo_target (
  identifier VARCHAR(100), currency VARCHAR(10), price_text VARCHAR(100),
  business_date DATE, market VARCHAR(10),
  PRIMARY KEY (identifier, business_date, market)
);
MERGE INTO imdi_demo_source KEY(identifier)
VALUES ('ISIN', 'SG7N95936343', 'Bonds', 'US', 1);
CREATE TABLE IF NOT EXISTS imdi_demo_static (
  identifier VARCHAR(100), instrument_name VARCHAR(200), currency VARCHAR(10),
  business_date DATE, market VARCHAR(10), PRIMARY KEY (identifier, business_date, market)
);
CREATE TABLE IF NOT EXISTS imdi_demo_equity_source (
  ticker VARCHAR(100) PRIMARY KEY, location VARCHAR(10), enabled INTEGER
);
MERGE INTO imdi_demo_source KEY(identifier)
VALUES ('ISIN', 'EU0000000001', 'Bonds', 'EU', 1);
MERGE INTO imdi_demo_equity_source KEY(ticker)
VALUES ('AG SP Equity', 'AP', 1);
CREATE TABLE IF NOT EXISTS imdi_test_synonym (
  identifier VARCHAR(100) PRIMARY KEY, instrument_code VARCHAR(100) NOT NULL
);
MERGE INTO imdi_test_synonym KEY(identifier) VALUES ('SG7N95936343', 'TAP-BOND-001');
CREATE TABLE IF NOT EXISTS imdi_transformed_record (
  feed_id VARCHAR(100), business_date DATE, instrument_code VARCHAR(100),
  dataset VARCHAR(200), record_index INTEGER, payload CLOB,
  PRIMARY KEY (feed_id, business_date, instrument_code, dataset, record_index)
);
