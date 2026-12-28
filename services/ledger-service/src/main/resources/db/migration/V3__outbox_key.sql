ALTER TABLE outbox_events ADD COLUMN partition_key UUID;
UPDATE outbox_events SET partition_key = (payload->>'senderWalletId')::uuid;
ALTER TABLE outbox_events ALTER COLUMN partition_key SET NOT NULL;
