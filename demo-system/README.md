# Sentinel store demo

A small Docker Compose system that every team member can run to exercise all four use cases against real
containers and HTTP endpoints. Orders checks inventory on every health request; notices answers on its own.
The arrow points from the caller to the service it needs.

```mermaid
flowchart LR
    orders["Orders API · localhost:18083"] -->|checks inventory| inventory["Inventory · localhost:18081"]
    notices["Store Notices · localhost:18082"]
```

All three services run the same `python:3.12-alpine`-based image and publish `GET /health` on the host
loopback interface. Each container has a Docker `HEALTHCHECK` every two seconds. Orders allows 500 ms for
inventory to respond. Every service accepts `POST /fail` and keeps that fault in memory until its process
restarts. No container has a restart policy, so only Sentinel's recovery brings a failed container back.

## 1. Build and start

With Docker Engine running in Linux container mode and the Compose plugin available, run these commands from
the repository root. The first build needs access to the Python base image.

```sh
cd demo-system
docker compose config --quiet
docker compose build
docker compose up -d --no-build
docker compose ps
```

Wait until all three containers show `healthy`. The demo network uses `10.231.54.0/28` so it can start even
when Docker's automatic address pools are full. If this subnet overlaps an existing network, set
`SENTINEL_DEMO_SUBNET` to an available private subnet before starting Compose.

The health checks and the orders → inventory call bypass any HTTP proxy that Docker passes into the
containers, so the demo also works on hosts with proxy settings. If you built the image before this change,
run `docker compose build` again.

## 2. Load the shared Sentinel configuration

[`sentinel/systems/`](sentinel/systems) holds the **Store demo** system with fixed IDs, so everyone gets the
same configuration:

| Service | Monitoring target | Notes |
|---|---|---|
| Inventory | Docker `sentinel-demo-inventory` | Recoverable by UC4 |
| Orders API | Docker `sentinel-demo-orders` | Requires Inventory |
| Store Notices | HTTP `http://127.0.0.1:18082/health` | Independent; exercises the HTTP checker |

Every service checks every 2 s with a 1 s timeout, and needs 2 failed checks to fail and 2 passing checks to
recover. Close Sentinel and import the demo configuration into Sentinel's data directory from `demo-system/`:

- PowerShell: `.\import-demo-system.ps1` (supports `-DataDir <path>` and `-WhatIf`)
- macOS or Linux: `sh ./import-demo-system.sh` (optional first argument overrides `~/.sentinel`)

## 3. Walk through UC1 to UC4

Go back to the repository root (`cd ..`) and start Sentinel with
`mvn compile exec:java -Dexec.mainClass=app.Sentinel`.

1. **UC1, Configure:** select **Store demo** to see the three services and the `Orders API → Inventory`
   dependency.
2. **UC2, Monitor:** choose **Store demo** and press **Start all** to monitor all three services. Use **Start**
   to monitor just the selected service. All three report healthy checks.
3. **Inject a fault** into inventory with one of the commands below. Inventory and orders fail; notices stays
   healthy.
4. **UC3, Incidents & Recovery:** choose **Store demo** and open the new incident. It records the inventory and
   orders failures, names inventory as the suspected cause of the orders failure, and leaves notices out.
5. **UC4:** in the incident's **Recovery** panel, press **Preview**, then **Confirm operation** and accept the
   dialog. Wait for fresh checks, then press **Check recovery progress** until the incident is resolved.

| Fault (from `demo-system/`) | What Docker reports | Operation UC4 offers |
|---|---|---|
| `curl -X POST http://localhost:18081/fail` (PowerShell: `curl.exe`) | running, healthcheck unhealthy | `RESTART` |
| `docker compose stop inventory` | exited | `START` |
| `docker compose pause inventory` | paused | `UNPAUSE` |

To check the endpoints by hand, request `http://localhost:18081/health`, `:18082/health` and `:18083/health`.
A failed service returns `503`.

## 4. Clean up

Stop monitoring in Sentinel, then run `docker compose down` to remove the demo containers and network. The
built image stays available for the next run.

To reset historical data (observations, incidents, and recovery records) while keeping saved system
configurations, close Sentinel and run from `demo-system/`:

- PowerShell: `.\clear-history.ps1` (supports `-DataDir <path>` and `-WhatIf`)
- macOS or Linux: `sh ./clear-history.sh` (optional first argument overrides `~/.sentinel`)

To remove all saved system configurations while keeping historical data, close Sentinel and run from
`demo-system/`:

- PowerShell: `.\clear-systems.ps1` (supports `-DataDir <path>` and `-WhatIf`)
- macOS or Linux: `sh ./clear-systems.sh` (optional first argument overrides `~/.sentinel`)

Or remove only `~/.sentinel/systems/5e17a9c0-4d2b-4c1e-9a10-0d3e5f000001.json` if you want to keep other
systems in Sentinel.

## Test results

Measured on Windows 11 with Docker Desktop (Engine 29.7.2, Compose 5.4.0) and JDK 11.

**Containers alone.** The first build took 6.0 s including the base image download. From
`docker compose up -d --no-build` until all three containers were healthy and all endpoints returned `200`
took 6.3 s, using 51 MiB of memory in total. One `POST /fail` made inventory and orders return `503` while
notices stayed at `200`; restarting inventory alone brought all three back to `200`.

**Full UC1–UC4 flow.** The walkthrough above was driven through the real Sentinel window, built from `main`
with all four use cases merged (UC4's outer layers arrived in #15), using a fresh data directory for each run:

| Fault | UC1 | UC2 | UC3 incident and cause | UC4 operation | Resolved |
|---|---|---|---|---|---|
| `POST /fail` | Loaded | 3 services monitored | Inventory + Orders; Inventory suspected | `RESTART` succeeded | Yes, about 10 s later |
| `docker stop` | Loaded | 3 services monitored | Inventory + Orders; Inventory suspected | `START` succeeded with the fix below | Yes |
| `docker pause` | Loaded | 3 services monitored | Inventory + Orders; Inventory suspected | `UNPAUSE` succeeded | Yes |

**START recovery fix.** The original walkthrough reproduced HTTP 400 because Docker rejected the streamed
request body. The stopped-container scenario passed end to end after sending the request without a body.
Sentinel now sends `START` that way and accepts HTTP 204 for a successful start or HTTP 304 if the
container is already running.
