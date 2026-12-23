# Service Status

A live radar of 17 real services, each checked every minute. Every service is a plane, and the faster it answers, the closer it is to the centre. The list includes my own projects and the APIs they depend on.

[![CI](https://github.com/atinder-harika/service-status/actions/workflows/full-stack-ci.yml/badge.svg?branch=main)](https://github.com/atinder-harika/service-status/actions/workflows/full-stack-ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

**Live: [status.atinder.dev](https://status.atinder.dev)** · [API](https://service-status-backend-production.up.railway.app/api/services) · [Metrics](https://service-status-backend-production.up.railway.app/actuator/prometheus)

## How it works

```mermaid
flowchart LR
    A[Spring Boot API on Railway] -->|WebSocket: each finished check| B[React page on GitHub Pages]
    B -->|loads the list once| A
    A <--> DB[(PostgreSQL)]
    A -->|one virtual thread per check| S[17 monitored services]
    O[Admin] -->|JWT| A
    P[Prometheus and Grafana, run locally] -->|reads metrics| A
```

1. Every 60 seconds the backend requests each service, all at the same time.
2. An error, or no answer within 5 seconds, counts as down.
3. The result is saved in PostgreSQL, with its response time, and pushed to every open page over a WebSocket.
4. If a service fails twice in a row, everyone who turned on alerts gets a push notification. The page installs as an app on a phone or PC.
5. If the connection drops, the page reconnects every 10 seconds and reloads the list.
6. Anyone can read. Adding or removing a service needs an admin token.

## Built with

- **Backend:** Java 21, Spring Boot 3.5, Spring Security (JWT), Spring Data JDBC, WebSocket, Flyway, PostgreSQL
- **Frontend:** React, TypeScript, Vite
- **Monitoring:** Micrometer, Prometheus, Grafana
- **Tests and delivery:** JUnit, Mockito, Testcontainers, Vitest, GitHub Actions, Docker, Railway, GitHub Pages

## Run it locally

The whole backend with metrics, using Docker:

```bash
docker compose -f ops/docker-compose.yml up --build
```

Then open Grafana on http://localhost:3001. To run the backend and frontend by hand, see [SETUP.md](SETUP.md).

## Engineering decisions

- **Virtual threads for the checks.** One check at a time meant a few dead services delayed everyone. In a 44 minute test with 60 services, half of them hanging or dead, the median time between checks of a service fell from 180 to 35 seconds.
- **The socket timeout fires first.** Two equal 5 second timeouts raced each other and wrote 754 errors to the log in 44 minutes. Now one is a backstop, and a test guards the order.
- **Push, not polling.** The server knows when a check finishes, so it sends that one result. Pages used to ask for the whole list every 30 seconds.
- **A hard memory cap.** Railway charges for memory by the hour. Capping the JVM cut committed memory by 46%, from 442 to 239 MB.

The reasons, the trade-offs and why the first version kept crashing are in [NOTES.md](NOTES.md).

## Limits

- It stores only the latest result for each service, so there's no uptime history.
- There's one admin login and no user accounts.

## Credits

Built by Atinder Harika. Licensed under [MIT](LICENSE).
