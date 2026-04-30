# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

SmartOps MVP is a property-focused smart building operations platform for commercial complexes (demo: "Shanghai Mall"). It handles BMS/BA telemetry, energy metering, alarms, work orders, patrol tasks, and low-risk control writeback.

## Build & Run Commands

There is no top-level build script. Each sub-project is built independently.

**Platform (Spring Boot backend, port 8080)**
```bash
cd ops-platform
mvn clean install                           # build all modules
mvn -pl ops-api spring-boot:run             # run platform API
mvn test                                    # run all tests
mvn -pl ops-api test                        # run single module tests
mvn -pl ops-api -Dtest=PlatformControllerTest test  # run one test class
```

**Gateway (Spring Boot, port 8090)**
```bash
cd ops-gateway
mvn clean install
mvn -pl gateway-core spring-boot:run
mvn test
```

**Web Admin (React/Vite, port 5173)**
```bash
cd ops-web/admin
npm install && npm run dev
npm run build                               # tsc && vite build
npm run preview
```

**Web Screen (React/Vite, port 5174)**
```bash
cd ops-web/screen
npm install && npm run dev
npm run build                               # tsc && vite build
npm run preview                             # preview on 4174
```

**Mobile App (Flutter)**
```bash
cd ops-app
flutter pub get && flutter run
flutter test
flutter analyze                             # Dart static analysis
```

**Full Stack (Docker Compose)**
```bash
cd deploy/docker-compose
docker-compose up                           # EMQX + TimescaleDB + platform + gateway
```

## Architecture

### Monorepo Layout

- **ops-platform/** — Spring Boot 3.3.2 multi-module backend (Java 17, Maven). `ops-api` is the deployable entry point that depends on all other modules.
- **ops-gateway/** — Gateway service with SPI-based protocol driver plugins (Java 17, Maven). `gateway-core` is the deployable entry point.
- **ops-web/admin/** — React 18 + TypeScript admin operations console (Vite)
- **ops-web/screen/** — React 18 + TypeScript situation screen for large displays (Vite)
- **ops-app/** — Flutter mobile app (Dart)
- **deploy/** — Docker Compose config and delivery documentation

### Data Flow

1. Gateway collects device telemetry via protocol drivers (Modbus TCP, OPC UA — BACnet/MQTT bridge are stubs)
2. Gateway publishes via MQTT to EMQX broker (or HTTP fallback to platform)
3. Platform ingests telemetry, stores in DB, evaluates threshold rules
4. Rules engine generates alarms + recommendations when thresholds exceeded
5. Frontends query platform REST API for dashboards

### ops-platform Modules

| Module | Purpose |
|--------|---------|
| **ops-core** | Domain model records (TelemetryRecord, AlarmEvent, WorkOrder, PatrolTask, ControlCommand, etc.) |
| **ops-timeseries** | Telemetry storage, energy snapshot computation (cumulative delta / power integral modes) |
| **ops-rules** | Threshold-based rule engine — generates AlarmEvent + Recommendation |
| **ops-control** | Low-risk writeback with time-window gating (6AM-11PM), audit trail |
| **ops-auth** | Session-based token auth (BCrypt, stateless filter chain) |
| **ops-admin** | Asset/point catalog, gateway collector CRUD, work order/patrol management |
| **ops-ingest** | Bridge between telemetry input and storage + rule evaluation |
| **ops-api** | Spring Boot app, REST controllers, MQTT subscriber |

### ops-gateway Modules

| Module | Purpose |
|--------|---------|
| **gateway-spi** | `ProtocolCollector` interface + config/result types |
| **gateway-core** | Spring Boot app, polling service, MQTT publisher, platform config sync |
| **gateway-driver-plc4x** | Modbus TCP collector via Apache PLC4X |
| **gateway-driver-opcua** | OPC UA collector via Apache PLC4X |
| **gateway-driver-bacnet** | BACnet descriptor (stub) |
| **gateway-driver-mqtt-bridge** | MQTT bridge descriptor (stub) |

### Key Architectural Patterns

- **SPI plugin pattern (gateway)**: `ProtocolCollector` interface; drivers register as Spring beans, selected by protocol string in `GatewayPollingService`
- **MQTT topics**: `telemetry/v1/{projectId}/{deviceId}` for telemetry, `gateway/v1/{gatewayId}/status` for gateway health
- **Auth**: Bearer tokens (`smops-*`) stored in `app_sessions` table; public endpoints: `/api/auth/login`, `/api/telemetry`
- **Energy aggregation**: `CUMULATIVE_DELTA` for cumulative meters, `POWER_INTEGRAL` for power readings
- **Control gating**: requires `lowRiskWritable` flag on point + time window check
- **Gateway config sync**: gateway pulls collector configs from platform REST API on interval, falls back to local `application.yml`

### Database

Schema defined in `ops-platform/ops-api/src/main/resources/schema.sql`, auto-executed on startup. Dev default: H2 file-based. Production (Docker): PostgreSQL/TimescaleDB. Key tables: `asset_nodes`, `point_definitions`, `telemetry_records`, `alarm_events`, `recommendations`, `work_orders`, `patrol_tasks`, `app_users`, `app_sessions`, `gateway_collectors`, `gateway_collector_points`.

### Default Credentials

- `ops.admin` / `smartops123` (ADMIN + DUTY_MANAGER)
- `shift.lead` / `smartops123` (DUTY_MANAGER)

### Platform REST API

All under `/api`. Key endpoints: `/api/auth/login`, `/api/overview`, `/api/assets`, `/api/points`, `/api/telemetry`, `/api/alarms`, `/api/recommendations`, `/api/work-orders`, `/api/patrol-tasks`, `/api/control`, `/api/gateway/collectors`, `/api/gateway/status`. Full controller is `PlatformController` in ops-api.
