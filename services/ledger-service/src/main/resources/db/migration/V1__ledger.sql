CREATE TABLE wallets (
  id UUID PRIMARY KEY DEFAULT uuidv7(),
  owner_id UUID NOT NULL,
  account_type VARCHAR(10) NOT NULL DEFAULT 'CUSTOMER' CHECK (account_type IN ('CUSTOMER','SYSTEM')),
  currency CHAR(3) NOT NULL,
  balance NUMERIC(19,4) NOT NULL DEFAULT 0,
  status VARCHAR(10) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','FROZEN','CLOSED')),
  UNIQUE (owner_id, currency),
  CHECK (account_type = 'SYSTEM' OR balance >= 0));
CREATE TABLE transfers (
  id UUID PRIMARY KEY DEFAULT uuidv7(),
  reference_id VARCHAR(100) NOT NULL,
  sender_wallet_id UUID NOT NULL REFERENCES wallets,
  receiver_wallet_id UUID NOT NULL REFERENCES wallets,
  amount NUMERIC(19,4) NOT NULL CHECK (amount > 0),
  currency CHAR(3) NOT NULL,
  initiated_by UUID NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (initiated_by, reference_id),
  CHECK (sender_wallet_id <> receiver_wallet_id));
CREATE TABLE ledger_entries (
  id UUID PRIMARY KEY DEFAULT uuidv7(),
  transfer_id UUID NOT NULL REFERENCES transfers,
  wallet_id UUID NOT NULL REFERENCES wallets,
  entry_type VARCHAR(6) NOT NULL CHECK (entry_type IN ('DEBIT','CREDIT')),
  amount NUMERIC(19,4) NOT NULL CHECK (amount > 0),
  balance_after NUMERIC(19,4) NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (transfer_id, entry_type));
CREATE FUNCTION forbid_change() RETURNS trigger LANGUAGE plpgsql AS
  $$ BEGIN RAISE EXCEPTION 'ledger entries are immutable'; END $$;
CREATE TRIGGER ledger_immutable BEFORE UPDATE OR DELETE ON ledger_entries
  FOR EACH ROW EXECUTE FUNCTION forbid_change();
CREATE TABLE idempotency_records (
  user_id UUID NOT NULL,
  idempotency_key VARCHAR(128) NOT NULL,
  fingerprint CHAR(64) NOT NULL,
  transfer_id UUID REFERENCES transfers,
  PRIMARY KEY (user_id, idempotency_key));
CREATE TABLE outbox_events (
  id UUID PRIMARY KEY DEFAULT uuidv7(),
  aggregate_id UUID NOT NULL,
  event_type VARCHAR(100) NOT NULL,
  payload JSONB NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now());
INSERT INTO wallets (id, owner_id, account_type, currency)
VALUES ('00000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000000', 'SYSTEM', 'INR');
