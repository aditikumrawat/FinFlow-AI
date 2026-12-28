CREATE TABLE processed_events (event_id UUID PRIMARY KEY);
CREATE TABLE transfer_history (
  transfer_id UUID PRIMARY KEY,
  sender_wallet_id UUID NOT NULL,
  receiver_wallet_id UUID NOT NULL,
  amount NUMERIC(19,4) NOT NULL,
  currency CHAR(3) NOT NULL,
  occurred_at TIMESTAMPTZ NOT NULL);
