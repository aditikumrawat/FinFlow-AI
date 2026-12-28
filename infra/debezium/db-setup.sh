#!/bin/sh
set -e
run() { psql -h postgres -U postgres -v ON_ERROR_STOP=1 "$@"; }
until [ "$(run -d ledger -tAc "SELECT count(*) FROM information_schema.columns WHERE table_name='outbox_events' AND column_name='partition_key'")" = "1" ]; do sleep 2; done
run -c "ALTER ROLE ledger REPLICATION"
run -v pw="$FRAUD_DB_PASSWORD" <<'SQL'
SELECT format('CREATE USER fraud PASSWORD %L', :'pw') WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='fraud') \gexec
SELECT 'CREATE DATABASE fraud OWNER fraud' WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname='fraud') \gexec
SQL
run -c "ALTER ROLE fraud REPLICATION"
