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

## Restore into a separate PostgreSQL instance

Create a second Compose project with a new database volume and an environment file for the recovery instance. Leave both bootstrap settings blank in that environment. In a rehearsal, the second project can reuse the private socket directory after the source project has stopped. Use a different socket directory if both projects must run together.

```bash
set -euo pipefail
umask 077
source_compose=(docker compose --env-file "$rehearsal_env" -p "$rehearsal_project")
restore_compose=(docker compose --env-file "$restore_env" -p "$restore_project")
"${source_compose[@]}" exec -T postgres pg_dump -Fc -U lifeos lifeos > "$rehearsal_directory/lifeos.dump"
"${source_compose[@]}" stop
"${restore_compose[@]}" up -d --wait postgres
"${restore_compose[@]}" exec -T postgres pg_restore --exit-on-error -U lifeos -d lifeos \
    < "$rehearsal_directory/lifeos.dump"
"${restore_compose[@]}" up -d --no-build --wait
```

The second project must initialize a fresh, empty `lifeos` database. Confirm the restore through the API and by signing in and reopening a record in the browser. Check the second account still cannot read the first account's records or private feedback.

Production recovery also needs an off-host backup and a check that it can be retrieved after loss of the original host. Treat dumps as sensitive because they contain account data and session state.
