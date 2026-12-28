#!/bin/sh
# Funds demo's wallet and sends 10 INR to demo2. Needs jq.
set -e
token() { curl -fsS http://localhost:8180/realms/finflow/protocol/openid-connect/token \
  -d grant_type=password -d client_id=finflow-web -d username=$1 -d password=demo123 | jq -r .access_token; }
call() { curl -fsS -X POST "http://localhost:8080/api/v1$2" -H "Authorization: Bearer $1" \
  -H "Idempotency-Key: $3" -H 'Content-Type: application/json' ${4:+-d "$4"}; }
A=$(token demo); B=$(token demo2); ADMIN=$(token admin1); K=$(date +%s)-$$
FROM=$(call $A /wallets w | jq -r '.[0].id'); TO=$(call $B /wallets w | jq -r '.[0].id')
call $ADMIN /admin/wallets/$FROM/funding f$K "{\"amount\":\"100\",\"referenceId\":\"f$K\"}"; echo
call $A /transfers t$K "{\"senderWalletId\":\"$FROM\",\"receiverWalletId\":\"$TO\",\"amount\":\"10\",\"currency\":\"INR\",\"referenceId\":\"t$K\"}"; echo
