-- How long the last successful check took. Null when the service is down or not checked yet.
ALTER TABLE services ADD COLUMN IF NOT EXISTS response_ms INTEGER;
