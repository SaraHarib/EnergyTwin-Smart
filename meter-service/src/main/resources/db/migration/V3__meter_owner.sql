ALTER TABLE meters
    ADD COLUMN owner_subject VARCHAR(128);

CREATE INDEX idx_meters_owner_subject
    ON meters(owner_subject);
