-- Default staging adapter preserves every transformed value in payload.
-- Replace per output with actual target INSERT(s), binding the typed field parameters.
INSERT INTO imdi_transformed_record (feed_id, business_date, instrument_code, dataset, record_index, payload)
VALUES (:feed, :businessDate, :instrumentCode, :dataset, :recordIndex, :payload)
