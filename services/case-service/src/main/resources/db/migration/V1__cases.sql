CREATE TABLE processed_events (event_id UUID PRIMARY KEY);
CREATE TABLE cases (
  id UUID PRIMARY KEY DEFAULT uuidv7(),
  transfer_id UUID NOT NULL UNIQUE,
  sender_wallet_id UUID NOT NULL,
  score INT NOT NULL,
  reasons TEXT NOT NULL,
  status VARCHAR(10) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','CONFIRMED','DISMISSED')),
  note TEXT,
  decided_by UUID,
  decided_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now());
CREATE TABLE outbox_events (
  id UUID PRIMARY KEY DEFAULT uuidv7(),
  aggregate_id UUID NOT NULL,
  partition_key UUID NOT NULL,
  event_type VARCHAR(100) NOT NULL,
  payload JSONB NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now());
