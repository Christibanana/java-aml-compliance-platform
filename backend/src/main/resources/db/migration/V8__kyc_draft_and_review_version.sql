ALTER TABLE aml_customer_kyc DROP CONSTRAINT ck_kyc_status;
ALTER TABLE aml_customer_kyc ADD CONSTRAINT ck_kyc_status
  CHECK (status IN ('DRAFT', 'PENDING', 'VERIFIED', 'REJECTED', 'EXPIRED'));
ALTER TABLE aml_customer_kyc_history ADD COLUMN data_version bigint;
ALTER TABLE aml_customer_kyc_history DROP CONSTRAINT ck_kyc_history_status;
ALTER TABLE aml_customer_kyc_history ADD CONSTRAINT ck_kyc_history_status
  CHECK (to_status IN ('DRAFT', 'PENDING', 'VERIFIED', 'REJECTED', 'EXPIRED'));
CREATE INDEX idx_kyc_pending ON aml_customer_kyc(status, submitted_at DESC)
  WHERE status = 'PENDING';
