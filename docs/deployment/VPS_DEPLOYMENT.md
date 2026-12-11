# Proposed VPS deployment

Reuse the existing host Nginx if confirmed active and compatible. Add an independent hostname and site after approval. Nginx serves an immutable frontend build from versioned directories and forwards API routes to a verified free loopback port. Docker Compose runs one non-root Spring Boot service and a dedicated PostgreSQL 18 database with a named volume on a private network. PostgreSQL has no host port mapping. Use a restricted management endpoint on an internal port and a safe authenticated System Health page. If no compatible edge is present, use Caddy with an approved isolated hostname and port ownership plan.

## Capacity and release procedure

- Build images and static assets on development hardware or CI. Deploy immutable image digests and versioned static assets. Keep one JVM and run workers in the same process with bounded concurrency.
- Initial estimate on the observed host is 640 MiB for API including a 384 MiB JVM heap, 384 MiB for PostgreSQL with 64 MiB shared buffers, 8 DB pool connections and one job worker. Leave headroom for host workloads and measure steady state plus backup peaks before accepting. Review available disk before each deploy. Start with a 20% free disk threshold and capped logs.
- Create a uniquely named Compose project and site. Use mounted secret files with restricted permissions, graceful shutdown, restart policy, readiness checks and a separate migration credential. Keep persistent attachments outside the image.
- Deploy to an isolated test environment first. Verify migration compatibility, restart persistence, health, authentication, workspace isolation, TLS renewal and isolated restore. Confirm the backup before migrations. Validate proxy config before any approved reload. Smoke test the new hostname and watch resource use.
- Roll back app and static manifests to previous versions only with schema compatibility. Otherwise use a forward fix or an explicitly approved recovery procedure. Configuration rollback is a separate application operation.
- Deliver production/dev Compose, environment template, image definitions, proxy sample and deploy, health, rollback, backup and restore scripts in implementation phases. Scripts must target an explicit project and refuse unsafe restore destinations. Never reuse the existing 8000 upstream or 5432 cluster by assumption.

Track readiness, connectivity, CPU, RAM, disk, request latency and errors, restart counts, job failures and last successful backup with bounded logs and existing host tooling. Alerting channel requires approval.
