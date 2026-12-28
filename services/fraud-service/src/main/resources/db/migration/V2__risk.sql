CREATE TABLE risk_assessments (
  transfer_id UUID PRIMARY KEY REFERENCES transfer_history,
  sender_wallet_id UUID NOT NULL,
  score INT NOT NULL CHECK (score BETWEEN 0 AND 100),
  flagged BOOLEAN NOT NULL,
  reasons TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now());
CREATE TABLE outbox_events (
  id UUID PRIMARY KEY DEFAULT uuidv7(),
  aggregate_id UUID NOT NULL,
  partition_key UUID NOT NULL,
  event_type VARCHAR(100) NOT NULL,
  payload JSONB NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now());
CREATE INDEX transfer_history_sender ON transfer_history (sender_wallet_id, receiver_wallet_id);
