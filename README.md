# SmartOps MVP Monorepo

This repository contains a private-deploy MVP for a property-focused smart building operations platform:

- `ops-platform`: Spring Boot multi-module backend
- `ops-gateway`: Java gateway and protocol adapters
- `ops-web`: React admin and operations screen
- `ops-app`: Flutter mobile app
- `deploy`: Docker Compose and delivery docs

The first implementation focuses on a runnable demo workflow:

1. Receive telemetry via HTTP/MQTT-compatible contract
2. Store recent readings in memory with a Timescale-ready abstraction
3. Trigger alarms and recommendations
4. Expose operations, energy, alarms, work orders, and control APIs
5. Render admin and large-screen dashboards
