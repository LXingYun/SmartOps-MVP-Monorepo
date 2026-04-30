#!/bin/bash
# EMQX Rule Engine initialization script
# Configures PostgreSQL data bridge and telemetry ingest rule via EMQX HTTP API

EMQX_API="http://localhost:18083/api/v5"
MAX_RETRIES=30
RETRY_INTERVAL=2

wait_for_emqx() {
    echo "Waiting for EMQX to be ready..."
    for i in $(seq 1 $MAX_RETRIES); do
        if curl -sf "$EMQX_API/status" > /dev/null 2>&1; then
            echo "EMQX is ready."
            return 0
        fi
        echo "  Attempt $i/$MAX_RETRIES - EMQX not ready yet, retrying in ${RETRY_INTERVAL}s..."
        sleep $RETRY_INTERVAL
    done
    echo "ERROR: EMQX did not become ready within $((MAX_RETRIES * RETRY_INTERVAL))s"
    return 1
}

create_pg_bridge() {
    echo "Creating PostgreSQL data bridge: smartops-timescaledb..."
    curl -sf -X POST "$EMQX_API/bridges" \
        -H "Content-Type: application/json" \
        -d '{
            "type": "postgresql",
            "name": "smartops-timescaledb",
            "enable": true,
            "server": "postgres:5432",
            "database": "smartops",
            "username": "smartops",
            "password": "smartops",
            "pool_size": 8,
            "sql_template": "INSERT INTO telemetry_records (project_id, device_id, point_code, ts, reading_value, quality, unit) VALUES (${project_id}, ${device_id}, ${point_code}, ${ts}, ${reading_value}, ${quality}, ${unit}) ON CONFLICT (project_id, device_id, point_code, ts) DO UPDATE SET reading_value = EXCLUDED.reading_value, quality = EXCLUDED.quality, unit = EXCLUDED.unit"
        }' && echo " OK" || echo " FAILED (may already exist)"
}

create_telemetry_rule() {
    echo "Creating Rule Engine rule: smartops-telemetry-ingest..."
    curl -sf -X POST "$EMQX_API/rules" \
        -H "Content-Type: application/json" \
        -d '{
            "id": "smartops-telemetry-ingest",
            "name": "SmartOps Telemetry Ingest",
            "enable": true,
            "sql": "SELECT payload.projectId AS project_id, payload.deviceId AS device_id, payload.ts AS ts, item.pointCode AS point_code, item.value * item.scale AS reading_value, item.quality AS quality, item.unit AS unit FROM \"telemetry/v1/#\", payload.points AS item",
            "actions": [
                {
                    "function": "bridge_postgresql:smartops-timescaledb"
                }
            ],
            "description": "Unnests telemetry points[] array and writes each point to telemetry_records with scaled value"
        }' && echo " OK" || echo " FAILED (may already exist)"
}

main() {
    wait_for_emqx || exit 1
    create_pg_bridge
    create_telemetry_rule
    echo "EMQX Rule Engine initialization complete."
}

main
