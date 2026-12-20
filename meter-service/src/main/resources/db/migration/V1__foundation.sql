CREATE TABLE service_events (
 id uuid PRIMARY KEY,
 event_type varchar(120) NOT NULL,
 created_at timestamptz NOT NULL DEFAULT now()
);
