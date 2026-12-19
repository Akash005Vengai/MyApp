# LifeOS

LifeOS is a planned self-hosted platform for invited users. Administrators will publish versioned configurations for modules, forms and views through Admin Studio. Workspace authorization applies to all private data.

Phase 0 is a design review. Start with the [requirements](docs/requirements/SRS.md), [architecture](docs/architecture/HLD.md), [VPS assessment](docs/deployment/VPS_ASSESSMENT.md) and [approval decisions](docs/decisions/PHASE_0.md). [PROJECT_STATUS.md](PROJECT_STATUS.md) records verified progress. [ROADMAP.md](ROADMAP.md) contains the delivery backlog.

## Phase 1 development

Use Java 21, Node 24.24.0 and Docker Compose on development hardware or CI. The Maven launcher downloads Maven 3.9.16 and verifies the official SHA-512 checksum.

1. Copy .env.example to .env and set a unique local database password. Keep LIFEOS_DEV_DATABASE_PORT and the JDBC URL in sync if changing the port.
2. Start the development database with `docker compose -f compose.dev.yaml up -d --wait`. It publishes only a loopback port and uses its own volume.
3. Supply LIFEOS_DATABASE_URL, LIFEOS_DATABASE_USER and LIFEOS_DATABASE_PASSWORD to the backend process. Run `./backend/mvnw spring-boot:run` from the repository root. The API listens on localhost:8090 and Actuator health on localhost:9090.
4. In frontend, run `npm ci` and `npm run dev`. Open the Vite URL. The page probes the backend through Vite's same-origin proxy.

Run `./scripts/verify.sh` with Docker available for the Maven build, architecture and PostgreSQL integration checks, frontend dependency audit, production build, and Chromium tests. The committed frontend lockfile is used by `npm ci`.
