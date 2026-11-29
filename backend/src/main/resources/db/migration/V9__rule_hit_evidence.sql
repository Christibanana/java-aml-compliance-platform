ALTER TABLE aml_rule_hit ADD COLUMN metric numeric(19,4);
ALTER TABLE aml_rule_hit ADD COLUMN threshold_value numeric(19,4);
ALTER TABLE aml_rule_hit ADD COLUMN parameters_json text;
ALTER TABLE aml_rule_hit ADD COLUMN window_start timestamptz;
ALTER TABLE aml_rule_hit ADD COLUMN window_end timestamptz;
