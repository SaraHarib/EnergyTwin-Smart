CREATE TABLE prediction_requests (
    id UUID PRIMARY KEY,
    request_key VARCHAR(120) NOT NULL UNIQUE,
    meter_id UUID NOT NULL,
    requested_for TIMESTAMPTZ,
    forecast_for TIMESTAMPTZ NOT NULL,
    historical BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    policy_version VARCHAR(50) NOT NULL DEFAULT 'auto-v1',

    selected_run_id UUID REFERENCES forecast_runs(id),
    predicted_kwh NUMERIC(14,6),
    selection_reason VARCHAR(100),
    error_code VARCHAR(100),

    attempt_count INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT prediction_status_check CHECK (
        status IN ('PENDING', 'RUNNING', 'COMPLETED', 'FAILED')
    ),
    CONSTRAINT prediction_positive_value CHECK (
        predicted_kwh IS NULL OR predicted_kwh >= 0
    ),
    CONSTRAINT prediction_completed_result CHECK (
        status <> 'COMPLETED'
        OR (selected_run_id IS NOT NULL AND predicted_kwh IS NOT NULL)
    )
);

CREATE INDEX idx_prediction_requests_meter
    ON prediction_requests (meter_id, created_at DESC);

CREATE INDEX idx_prediction_requests_status
    ON prediction_requests (status, updated_at);

CREATE TABLE forecast_outbox (
    event_id UUID PRIMARY KEY,
    request_id UUID NOT NULL UNIQUE
        REFERENCES prediction_requests(id),
    event_type VARCHAR(100) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    published_at TIMESTAMPTZ,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    attempt_count INTEGER NOT NULL DEFAULT 0,
    last_error VARCHAR(500)
);

CREATE INDEX idx_forecast_outbox_pending
    ON forecast_outbox (next_attempt_at, created_at)
    WHERE published_at IS NULL;