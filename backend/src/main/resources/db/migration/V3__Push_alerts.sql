-- The key that signs push messages. Made on first use, one row for good: a new key would break every subscription.
CREATE TABLE IF NOT EXISTS push_key (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    jwk TEXT NOT NULL
);

-- One row per browser that asked for alerts.
CREATE TABLE IF NOT EXISTS push_subscriptions (
    endpoint VARCHAR(1024) PRIMARY KEY,
    created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW()
);
