#!/bin/bash
# EMQX initialization script
# Default SmartOps delivery path uses platform-side MQTT ingest, so no EMQX
# database bridges or direct-write rules are created here.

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

main() {
    wait_for_emqx || exit 1
    echo "EMQX is ready. No default bridges or rules are required."
}

main
