#!/bin/bash
set -e
psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -v pw="$LEDGER_DB_PASSWORD" <<'SQL'
CREATE USER ledger WITH PASSWORD :'pw';
CREATE DATABASE ledger OWNER ledger;
SQL
