CREATE TABLE alert_rules (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  meter_id uuid NOT NULL,
  threshold_kwh numeric(14,6) NOT NULL CHECK (threshold_kwh >= 0),
  comparison varchar(8) NOT NULL DEFAULT 'GT' CHECK (comparison IN ('GT','GTE')),
  active boolean NOT NULL DEFAULT true,
  version bigint NOT NULL DEFAULT 1 CHECK (version >= 1),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  CHECK (updated_at >= created_at)
);
CREATE INDEX idx_rules_meter ON alert_rules(meter_id, active);

CREATE TABLE alerts (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  rule_id uuid NOT NULL REFERENCES alert_rules(id) ON DELETE RESTRICT,
  forecast_id uuid NOT NULL,
  meter_id uuid NOT NULL,
  forecast_for timestamptz NOT NULL,
  model_id varchar(80) NOT NULL CHECK (length(trim(model_id)) > 0),
  model_version varchar(50) NOT NULL CHECK (length(trim(model_version)) > 0),
  predicted_kwh numeric(14,6) NOT NULL CHECK (predicted_kwh >= 0),
  threshold_snapshot_kwh numeric(14,6) NOT NULL CHECK (threshold_snapshot_kwh >= 0),
  comparison_snapshot varchar(8) NOT NULL CHECK (comparison_snapshot IN ('GT','GTE')),
  rule_version bigint NOT NULL CHECK (rule_version >= 1),
  status varchar(18) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','ACKNOWLEDGED','RESOLVED')),
  detected_at timestamptz NOT NULL DEFAULT now(),
  acknowledged_at timestamptz,
  resolved_at timestamptz,
  CONSTRAINT uq_alert_rule_forecast UNIQUE (rule_id, forecast_id),
  CHECK (acknowledged_at IS NULL OR acknowledged_at >= detected_at),
  CHECK (resolved_at IS NULL OR resolved_at >= detected_at)
);
CREATE INDEX idx_alerts_meter_time ON alerts(meter_id, forecast_for DESC);

CREATE TABLE alert_events (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  alert_id uuid NOT NULL REFERENCES alerts(id) ON DELETE RESTRICT,
  action varchar(32) NOT NULL CHECK (length(trim(action)) > 0),
  from_status varchar(18) CHECK (from_status IN ('OPEN','ACKNOWLEDGED','RESOLVED')),
  to_status varchar(18) NOT NULL CHECK (to_status IN ('OPEN','ACKNOWLEDGED','RESOLVED')),
  actor_label varchar(100),
  occurred_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_events_alert ON alert_events(alert_id, occurred_at);

CREATE FUNCTION protect_alert_snapshot() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF (OLD.rule_id, OLD.forecast_id, OLD.meter_id, OLD.forecast_for,
      OLD.model_id, OLD.model_version, OLD.predicted_kwh,
      OLD.threshold_snapshot_kwh, OLD.comparison_snapshot, OLD.rule_version, OLD.detected_at)
     IS DISTINCT FROM
     (NEW.rule_id, NEW.forecast_id, NEW.meter_id, NEW.forecast_for,
      NEW.model_id, NEW.model_version, NEW.predicted_kwh,
      NEW.threshold_snapshot_kwh, NEW.comparison_snapshot, NEW.rule_version, NEW.detected_at) THEN
    RAISE EXCEPTION 'alert snapshot is immutable';
  END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER trg_alert_snapshot BEFORE UPDATE ON alerts
  FOR EACH ROW EXECUTE FUNCTION protect_alert_snapshot();

CREATE FUNCTION protect_alert_event() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION 'alert events are append-only';
END $$;
CREATE TRIGGER trg_alert_event_append_only BEFORE UPDATE OR DELETE ON alert_events
  FOR EACH ROW EXECUTE FUNCTION protect_alert_event();
