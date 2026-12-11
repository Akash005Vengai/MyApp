# Planned operations checks

| Symptom | Inspect first |
|---|---|
| HTTPS or proxy errors | DNS A/AAAA, certificate renewal status, proxy site and loopback readiness |
| Startup failure | Container exit reason, DB reachability, Flyway checksum and image/database compatibility |
| Sluggish requests | Host pressure, JVM and connection pool metrics, query plans and pagination |
| Stuck jobs | Lease expiry, oldest job age, retry count and sanitized error code |
| Backup stale | Scheduler status, storage headroom, repository connectivity and last verified snapshot |
| Access denied | Request ID, scoped membership and permission, published configuration and field classification |

Use sanitized logs and preserve the current deployment manifest during diagnosis. Prefer an isolated recovery or controlled roll-forward when a migration changed compatibility.
