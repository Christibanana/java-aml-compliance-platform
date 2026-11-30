CREATE INDEX idx_alert_owner_status_created ON aml_alert(assigned_to, status, created_at DESC);
CREATE INDEX idx_case_owner_status_created ON aml_case(investigator_id, status, created_at DESC);
CREATE INDEX idx_alert_history_operator_time ON aml_alert_history(operator_id, occurred_at DESC);
CREATE INDEX idx_case_history_operator_time ON aml_case_history(operator_id, occurred_at DESC);
