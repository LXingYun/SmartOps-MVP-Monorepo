# Gateway Protocol Setup

## Gateway runtime

- Gateway service port: `8090`
- Status endpoint: `GET /gateway/status`
- Manual polling all enabled collectors: `POST /gateway/poll`
- Manual polling single collector: `POST /gateway/poll/{collectorId}`
- Force sync collectors from platform: `POST /gateway/config/sync`
- Demo telemetry push: `POST /gateway/simulate`

## Platform config sync

- Gateway can pull collector config from platform `GET /api/gateway/collectors`
- Auth is performed via platform login using:
  - `SMARTOPS_GATEWAY_REMOTE_CONFIG_USERNAME`
  - `SMARTOPS_GATEWAY_REMOTE_CONFIG_PASSWORD`
- Remote sync toggles:
  - `SMARTOPS_GATEWAY_REMOTE_CONFIG_ENABLED`
  - `SMARTOPS_GATEWAY_REMOTE_CONFIG_LOCAL_FALLBACK`
  - `SMARTOPS_GATEWAY_REMOTE_CONFIG_SYNC_INTERVAL`
- If platform sync fails and local fallback is enabled, gateway falls back to local collector definitions in its own `application.yml`

## MQTT uplink

- Telemetry topic template: `telemetry/v1/{projectId}/{deviceId}`
- Gateway status topic template: `gateway/v1/{gatewayId}/status`
- Platform can subscribe to telemetry with:
  - `SMARTOPS_MQTT_INGEST_ENABLED`
  - `SMARTOPS_MQTT_INGEST_BROKER_URL`
  - `SMARTOPS_MQTT_INGEST_CLIENT_ID`
  - `SMARTOPS_MQTT_INGEST_TELEMETRY_TOPIC`
  - `SMARTOPS_MQTT_INGEST_GATEWAY_STATUS_TOPIC`
- Gateway can publish telemetry/status with:
  - `SMARTOPS_GATEWAY_MQTT_ENABLED`
  - `SMARTOPS_GATEWAY_MQTT_BROKER_URL`
  - `SMARTOPS_GATEWAY_MQTT_CLIENT_ID`
  - `SMARTOPS_GATEWAY_MQTT_HTTP_FALLBACK_ENABLED`
- If MQTT publishing fails and HTTP fallback is enabled, gateway falls back to `POST /api/telemetry`.
- Platform now stores the latest gateway status snapshot from MQTT, so the admin backend can display gateway health even when direct HTTP polling is temporarily unavailable.

## Modbus TCP collector

Default sample collector id: `lighting-modbus-demo`

Configuration fields:

- `protocol: MODBUS_TCP`
- `endpoint: modbus-tcp://<host>:<port>`
- `unit-id: <slave-id>`
- `points[].address`: PLC4X Modbus address syntax such as:
  - `holding-register:1`
  - `holding-register:20:UINT[10]`
  - `coil:1`

## OPC UA collector

Default sample collector id: `ahu-opcua-demo`

Configuration fields:

- `protocol: OPC_UA`
- `endpoint: opc.tcp://<host>:<port>`
- Optional auth:
  - `username`
  - `password`
- `points[].address`: PLC4X OPC UA address syntax such as:
  - `ns=2;s=HelloWorld/ScalarTypes/Boolean`
  - `ns=2;s=HelloWorld/ScalarTypes/Boolean;BOOL`
  - `ns=1;i=1337;DINT`

## Environment variables

- `SMARTOPS_PLATFORM_BASE_URL`
- `SMARTOPS_MQTT_INGEST_ENABLED`
- `SMARTOPS_MQTT_INGEST_BROKER_URL`
- `SMARTOPS_MQTT_INGEST_CLIENT_ID`
- `SMARTOPS_MQTT_INGEST_TELEMETRY_TOPIC`
- `SMARTOPS_MQTT_INGEST_GATEWAY_STATUS_TOPIC`
- `SMARTOPS_GATEWAY_MQTT_ENABLED`
- `SMARTOPS_GATEWAY_MQTT_BROKER_URL`
- `SMARTOPS_GATEWAY_MQTT_CLIENT_ID`
- `SMARTOPS_GATEWAY_POLLING_ENABLED`
- `SMARTOPS_GATEWAY_POLLING_DELAY`
- `SMARTOPS_MODBUS_ENDPOINT`
- `SMARTOPS_OPCUA_ENDPOINT`

## Notes

- Collectors are defined in [application.yml](/C:/Users/Crazy/Documents/Codex/2026-04-29/new-chat/ops-gateway/gateway-core/src/main/resources/application.yml).
- Both Modbus and OPC UA drivers publish the same telemetry envelope, either through MQTT topics or the existing `/api/telemetry` HTTP fallback.
- The sample collectors are disabled by default. Set `enabled: true` in gateway config before polling.
