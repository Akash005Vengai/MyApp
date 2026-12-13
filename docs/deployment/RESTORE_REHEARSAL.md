# LifeOS database restore rehearsal

Use an isolated Compose project with a dedicated volume, private socket directory and disposable credentials. Seed synthetic records and feedback through the API, and confirm a second account cannot read them. Run these commands against the rehearsal project from the repository root.

```bash
set -euo pipefail
umask 077
compose=(docker compose --env-file "$rehearsal_env" -p "$rehearsal_project")
"${compose[@]}" exec -T postgres pg_dump -Fc -U lifeos lifeos > "$rehearsal_directory/lifeos.dump"
"${compose[@]}" exec -T postgres createdb -U lifeos -T template0 lifeos_restore
"${compose[@]}" exec -T postgres pg_restore --exit-on-error -U lifeos -d lifeos_restore \
    < "$rehearsal_directory/lifeos.dump"
```

Use a fresh destination database for each attempt. Create a Compose override for the rehearsal backend with the following values.

```yaml
services:
  backend:
    environment:
      LIFEOS_DATABASE_URL: jdbc:postgresql://postgres:5432/lifeos_restore
      LIFEOS_BOOTSTRAP_EMAIL: ""
      LIFEOS_BOOTSTRAP_PASSWORD_FILE: ""
```

Apply the override with `"${compose[@]}" -f compose.yaml -f "$restore_override" up -d --no-build --wait --wait-timeout 150`. Restart the rehearsal gateway to clear its cache of the backend address. Verify the gateway serves the restored record and feedback to the original owner and enforces the same access restrictions for the second account. Stop the rehearsal when finished.

The rehearsal restores into another database on the same PostgreSQL instance. Production recovery also needs an off-host backup, a separate recovery instance and a check that the backup can be retrieved after loss of the original host. Treat dumps as sensitive because they contain account data and session state.
