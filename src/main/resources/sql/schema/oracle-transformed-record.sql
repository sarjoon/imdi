-- Optional staging adapter schema. Apply deliberately during deployment, never at job startup.
-- Real TAP target INSERTs may replace this adapter independently for every output dataset.
CREATE TABLE imdi_transformed_record (
    feed_id VARCHAR2(100) NOT NULL,
    business_date DATE NOT NULL,
    instrument_code VARCHAR2(100) NOT NULL,
    dataset VARCHAR2(200) NOT NULL,
    record_index NUMBER(10) NOT NULL,
    payload CLOB NOT NULL,
    CONSTRAINT imdi_transformed_record_pk PRIMARY KEY
        (feed_id, business_date, instrument_code, dataset, record_index)
)
