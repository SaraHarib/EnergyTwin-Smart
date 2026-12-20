CREATE TABLE meters (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    external_id VARCHAR(120) NOT NULL UNIQUE,
    display_name VARCHAR(200) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT ck_meters_external_id
        CHECK (length(trim(external_id)) > 0),
    CONSTRAINT ck_meters_display_name
        CHECK (length(trim(display_name)) > 0)
);

CREATE TABLE observations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    meter_id UUID NOT NULL REFERENCES meters(id)
        ON DELETE RESTRICT,
    interval_start_utc TIMESTAMPTZ NOT NULL,
    consumption_kwh NUMERIC(14,6) NOT NULL,
    source_name VARCHAR(80) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT ck_observations_nonnegative
        CHECK (consumption_kwh >= 0),

    CONSTRAINT ck_observations_source
        CHECK (length(trim(source_name)) > 0),

    CONSTRAINT ck_observations_hour
        CHECK (
            date_trunc('hour', interval_start_utc AT TIME ZONE 'UTC')
            = interval_start_utc AT TIME ZONE 'UTC'
        ),

    CONSTRAINT uq_meter_interval
        UNIQUE (meter_id, interval_start_utc)
);

CREATE INDEX idx_observations_meter_time
    ON observations(meter_id, interval_start_utc DESC);
