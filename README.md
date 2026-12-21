[![Logo](./documentation/images/logo-full-width.png)](https://bus-tracker.fr)

[![Quality Gate Status](https://sonarcloud.io/api/project_badges/measure?project=bus-tracker-app&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=bus-tracker-app)
[![Discord](https://dcbadge.limes.pink/api/server/DpwtEU4qBg)](https://discord.gg/DpwtEU4qBg)

**Bus Tracker** is an application for tracking public transport vehicles in real time. It relies on
open data published by transport authorities and operators.

As of December 2026, it covers over 350 networks: most of the biggest French ones, and a few abroad.

## Links

- Website: [https://bus-tracker.fr](https://bus-tracker.fr)
- Uptime: [https://uptime.bus-tracker.fr](https://uptime.bus-tracker.fr/status/bus-tracker)
- Discord: [https://discord.gg/DpwtEU4qBg](https://discord.gg/DpwtEU4qBg)
- E-mail: [contact@bus-tracker.fr](mailto:contact@bus-tracker.fr)
- MCP server (read-only, no authentication): `https://bus-tracker.fr/api/mcp`

## Tech architecture

```mermaid
flowchart LR
    feeds([GTFS & GTFS-RT feeds]) --> gtfs[GTFS provider<br/>one process per configuration]
    apis([Operator-specific APIs]) --> others[Other providers<br/>flowly, hawk, idelis, rtm]
    gtfs <--> redis{{Redis}}
    others --> redis
    redis <--> server[Server]
    server <--> database[(PostgreSQL)]
    server <-->|REST & WebSocket| client[Web client]
    server -->|MCP| assistants([AI assistants])
```

- **Providers** (`providers/`, Rust) collect data and publish vehicle journeys to Redis. The GTFS provider also publishes
  stops, line paths and service alerts, and answers the server's requests for upcoming departures.
- **Server** (`apps/server`, TypeScript on Bun with Hono) keeps current journeys in memory, records vehicle activity in
  PostgreSQL and serves the data to end users.
- **Client** (`apps/client`, React with Vite and MapLibre) is the web application, installable as a PWA.
- **Libraries** (`libraries/`) hold the code shared between TypeScript packages, including the data contracts.

## How to run

Before running the project, please ensure you have:

- Docker Engine
- Node.js, in the version given by [`.nvmrc`](./.nvmrc), with `pnpm`'s wrapper enabled (`corepack enable`)
- [Bun](https://bun.sh) 1.5+, which runs the server
- a stable [Rust](https://rustup.rs) toolchain, which builds the providers

Now, to run the project:

1. Install dependencies: `pnpm install`
2. Start PostgreSQL and Redis: `docker compose up -d`
3. Build the shared libraries: `pnpm --filter "./libraries/*" build`
4. Copy `apps/server/.env.example` to `apps/server/.env`, then fill in:
   - the `PG_*` variables, with host `localhost`, port `5432` and the credentials found in [`compose.yml`](./compose.yml)
   - `REPORT_HASH_SECRET`, with any random string (the server refuses to start without it)
5. Start the server, which also applies database migrations: `pnpm dev:server`
6. Start the client: `pnpm dev:client`
7. Start one or more providers (e.g.: `pnpm dev:gtfs rouen`)
8. Head to [http://localhost:3000](http://localhost:3000)

To work on the client alone, skip steps 2 and 4 to 7 and run `pnpm dev:client:prod`, which uses the production API.

### Providers

| Provider | Command                                     | Settings                                                                           |
| -------- | ------------------------------------------- | ---------------------------------------------------------------------------------- |
| GTFS     | `pnpm dev:gtfs <configuration>`             | Configurations are listed in [`config/mod.rs`](./providers/gtfs/src/config/mod.rs) |
| Flowly   | `pnpm dev:flowly <flowly id> <network ref>` |                                                                                    |
| Hawk     | `pnpm dev:hawk`                             | `NETWORK_REF`, `HAWK_ID`, `INFO_TOKEN` and optionally `OPERATOR_REF`               |
| Idelis   | `pnpm dev:idelis`                           |                                                                                    |
| RTM      | `pnpm dev:rtm`                              |                                                                                    |

Providers connect to `redis://127.0.0.1:6379` unless `REDIS_URL` is set. Some GTFS sources need an API key, passed as an
environment variable.

### Checks

- Lint and formatting: `pnpm check` (`pnpm check:fix` to apply fixes)
- Server tests: `pnpm -C apps/server test`
- GTFS provider tests: `cargo test --manifest-path providers/gtfs/Cargo.toml`

## Around the app

These components are involved in Bus Tracker in some way:

- [GTFS-RT Generator – LiA (Le Havre)](https://github.com/kevinbioj/gtfsrt-lia)
- [GTFS-RT Generator – Astuce / TCAR (Rouen)](https://github.com/kevinbioj/gtfsrt-tcar)
- [GTFS-RT Generator – Île-de-France Mobilités (rail & subway only)](https://github.com/kevinbioj/gtfsrt-idfm)

## License

This app is licensed under the **General Public License 3.0**, please refer to [LICENSE](./LICENSE) for any more information.
