CREATE TABLE forecast_models (
    model_id varchar(80) NOT NULL,
    model_version varchar(50) NOT NULL,
    family varchar(40) NOT NULL,
    artifact_sha256 varchar(64),
    preprocessing_version varchar(80) NOT NULL,
    available boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (model_id, model_version)
);

CREATE TABLE forecast_runs (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    request_key varchar(120) UNIQUE NOT NULL,
    meter_id uuid NOT NULL,
    model_id varchar(80) NOT NULL,
    model_version varchar(50) NOT NULL,
    issued_at timestamptz NOT NULL DEFAULT now(),
    forecast_for timestamptz NOT NULL,
    window_start timestamptz NOT NULL,
    window_end timestamptz NOT NULL,
    input_hash varchar(64) NOT NULL,
    status varchar(16) NOT NULL CHECK (status IN ('PENDING', 'SUCCEEDED', 'FAILED')),
    predicted_kwh numeric(14,6) CHECK (predicted_kwh >= 0),
    latency_ms bigint CHECK (latency_ms >= 0),
    error_code varchar(80),
    CONSTRAINT forecast_window CHECK (window_start < window_end),
    CONSTRAINT forecast_no_future CHECK (window_end <= forecast_for),
    CONSTRAINT prediction_when_success CHECK (status <> 'SUCCEEDED' OR predicted_kwh IS NOT NULL)
);

CREATE INDEX idx_runs_meter_time ON forecast_runs (meter_id, forecast_for DESC);

CREATE TABLE forecast_evaluations (
    run_id uuid PRIMARY KEY REFERENCES forecast_runs (id),
    source_observation_id uuid,
    actual_kwh numeric(14,6) NOT NULL CHECK (actual_kwh >= 0),
    absolute_error numeric(14,6) NOT NULL CHECK (absolute_error >= 0),
    squared_error numeric(20,8) NOT NULL CHECK (squared_error >= 0),
    evaluated_at timestamptz NOT NULL DEFAULT now()
);
