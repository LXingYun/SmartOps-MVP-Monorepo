# Gateway Protocol Setup

## Default runtime

- Default delivery path is now `platform + EMQX + NeuronEX`.
- NeuronEX HTTP API / Web UI port: `8085`
- Platform runtime endpoints stay the same:
  - `GET /api/gateway/status`
  - `POST /api/gateway/status/sync`
- `ops-gateway` stays in the repo for migration and simulation, but it is no longer part of the default compose stack.

## Platform-managed collector sync

- Platform remains the single source of truth for collector configuration at `GET /api/gateway/collectors`.
- When `SMARTOPS_NEURONEX_ENABLED=true`, the platform sync service upserts NeuronEX south nodes, one fixed group `default`, tags, and the MQTT north app.
- Mapping rules:
  - `collectorId -> NeuronEX south node name`
  - `pollIntervalMillis -> default group interval`
  - `pointCode -> tag name`
  - `dataType / attribute / address / unit / scale -> tag settings`
- Disabled collectors are stopped in NeuronEX, but not deleted.

## MQTT flow

- Legacy telemetry remains supported on `telemetry/v1/{projectId}/{deviceId}`.
- NeuronEX uplink topic: `neuronex/v1/uplink`
- NeuronEX status topic: `neuronex/v1/status`
- NeuronEX write request topic: `neuronex/v1/write/req`
- NeuronEX write response topic: `neuronex/v1/write/resp`
- Compatibility ACK topic remains `control_ack/v1/{projectId}/{deviceId}`.
- Platform subscriptions:
  - `SMARTOPS_MQTT_INGEST_ENABLED`
  - `SMARTOPS_MQTT_INGEST_BROKER_URL`
  - `SMARTOPS_MQTT_INGEST_CLIENT_ID`
  - `SMARTOPS_MQTT_INGEST_TELEMETRY_TOPIC`
  - `SMARTOPS_MQTT_INGEST_GATEWAY_STATUS_TOPIC`
  - `SMARTOPS_MQTT_INGEST_DIRECT_WRITE_ENABLED`
- NeuronEX management:
  - `SMARTOPS_NEURONEX_ENABLED`
  - `SMARTOPS_NEURONEX_BASE_URL`
  - `SMARTOPS_NEURONEX_USERNAME`
  - `SMARTOPS_NEURONEX_PASSWORD`
  - `SMARTOPS_NEURONEX_UPLINK_TOPIC`
  - `SMARTOPS_NEURONEX_STATUS_TOPIC`
  - `SMARTOPS_NEURONEX_WRITE_REQ_TOPIC`
  - `SMARTOPS_NEURONEX_WRITE_RESP_TOPIC`

## Storage path

- Business tables stay in PostgreSQL.
- Telemetry and energy history now default to `TDengine`.
- Required TDengine settings:
  - `SMARTOPS_TDENGINE_ENABLED`
  - `SMARTOPS_TDENGINE_JDBC_URL`
  - `SMARTOPS_TDENGINE_USERNAME`
  - `SMARTOPS_TDENGINE_PASSWORD`
  - `SMARTOPS_TDENGINE_DATABASE`
  - `SMARTOPS_TDENGINE_AUTO_INIT`
- `telemetry_records` remains in the platform schema as a fallback path for local development or TDengine-disabled runs.
- Default compose disables EMQX database bridges; telemetry is ingested by the platform over MQTT and then written to TDengine.

## Collector address conventions

Default sample collector id: `lighting-modbus-demo`

- `protocol: MODBUS_TCP`
- `endpoint: modbus-tcp://<host>:<port>`
- `unitId: <slave-id>`
- `points[].address`: NeuronEX Modbus TCP style such as:
  - `1!400001`
  - `1!400020`
  - `1!00001`

Default sample collector id: `ahu-opcua-demo`

- `protocol: OPC_UA`
- `endpoint: opc.tcp://<host>:<port>`
- Optional auth:
  - `username`
  - `password`
- `points[].address`: OPC UA node ids such as:
  - `ns=2;s=Demo.Dynamic.Scalar.Double`
  - `ns=2;s=Demo.Dynamic.Scalar.Boolean`

BACnet is now supported as a platform-configurable NeuronEX southbound option:

- `protocol: BACNET`
- `endpoint: bacnet://<host>:<port>`

## Notes

- Sample collectors are disabled by default. Enable them in the admin collector editor before syncing.
- Manual edits made inside the NeuronEX console are not written back to platform config and may be overwritten on the next platform sync.
- `MQTT_BRIDGE` remains out of the NeuronEX replacement scope for this MVP revision.
