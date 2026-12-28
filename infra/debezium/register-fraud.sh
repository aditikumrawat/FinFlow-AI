#!/bin/sh
set -e
curl -fsS --retry 60 --retry-delay 2 --retry-all-errors -X PUT \
  -H 'Content-Type: application/json' http://connect:8083/connectors/fraud-outbox/config -d @- <<JSON
{
  "connector.class": "io.debezium.connector.postgresql.PostgresConnector",
  "plugin.name": "pgoutput",
  "database.hostname": "postgres",
  "database.port": "5432",
  "database.user": "fraud",
  "database.password": "$FRAUD_DB_PASSWORD",
  "database.dbname": "fraud",
  "topic.prefix": "fraud",
  "slot.name": "fraud_outbox",
  "table.include.list": "public.outbox_events",
  "publication.autocreate.mode": "filtered",
  "key.converter": "org.apache.kafka.connect.storage.StringConverter",
  "value.converter": "org.apache.kafka.connect.storage.StringConverter",
  "transforms": "outbox",
  "transforms.outbox.type": "io.debezium.transforms.outbox.EventRouter",
  "transforms.outbox.table.field.event.key": "partition_key",
  "transforms.outbox.route.by.field": "event_type",
  "transforms.outbox.route.topic.replacement": "\${routedByValue}"
}
JSON
