# LifeOS first production release

Proposed scope is the current Reading Tracker workflow, including sign-in, workspace isolation, module publishing and private feedback. Confirm this scope before launch. Use the [VPS runbook](VPS_DEPLOYMENT.md) for host configuration. Record the commit, image tag, test results and operator decisions in PROJECT_STATUS.md without secrets. Stop at any failed check.

## 1. Produce a reproducible candidate

- [x] Use a build environment with Java 21, Node from frontend/.nvmrc (24.24.0), Maven and npm registry access and authorized Docker access. The deployment host also needs these because the first installation reruns verification.
- [x] Resolve dependencies, review and commit frontend/package-lock.json and all required source, scripts and deployment files. Check for secrets and exclude production configuration. Obtain approval before pushing.
- [x] From a clean checkout run ./scripts/verify.sh. Require Maven verification, ArchUnit, real PostgreSQL tests, npm clean install, high severity audit, frontend tests, production build and Chromium tests to pass. Check for skipped suites.
- [x] Review backend dependencies and built images for vulnerabilities and resolve release blockers.

The clean Git export of `3d42f4a` passed `scripts/verify.sh` on 2026-12-18. It passed 11 backend tests with no skips, 3 frontend tests, 16 Chromium tests and npm audit with zero findings. GitHub returned no push or pull-request workflow run for this commit.

Trivy 0.77.0 reported the following high and critical package findings. The database results include a finding in the Go standard library bundled in the `gosu` executable.

| Image | Critical | High |
|---|---:|---:|
| Deployed backend, including Java dependencies | 0 | 0 |
| Previous gateway | 0 | 9 |
| Patched gateway now running | 0 | 0 |
| Deployed PostgreSQL 18.7 | 2 | 115 |
| Current upstream PostgreSQL 18.7 on Debian | 2 | 103 |
| Current upstream PostgreSQL 18.7 on Alpine | 1 | 33 |

The patched gateway passed Nginx validation and served the homepage and portal routes over a private socket. It is committed in `3d42f4a`. The current database image alternatives still have findings to review. Evaluate any database base-image change with a logical backup and restore before using it with the production data. Production subsequently started on release `147d918` with the patched gateway.

Debian lists the scanned Trixie libxml2 package as vulnerable and classifies the issue as minor. The Go finding concerns TLS session resumption in the Go standard library bundled with gosu. The scan establishes package presence. Application reachability remains unverified. [Debian libxml2 advisory](https://security-tracker.debian.org/tracker/CVE-2026-6653) · [Go TLS advisory](https://pkg.go.dev/vuln/GO-2026-4337).

The Phase 1 follow-up matched the running `147d918` gateway, backend and database image IDs to the scan reports. Production smoke checks passed and a fresh npm audit returned zero findings. Application build and test inputs are unchanged from the verified `3d42f4a` export. GitHub reported no push or pull-request workflow runs for `147d918`.

### Patched PostgreSQL candidate

Build the candidate from the repository root. The [Dockerfile](../../infrastructure/docker/postgres.Dockerfile) pins PostgreSQL 18.7 Alpine, upgrades the BusyBox packages and rebuilds the upstream `gosu` release with Go 1.27.5. Scan the exact image before rehearsal or deployment.

```bash
docker build --platform linux/amd64 -f infrastructure/docker/postgres.Dockerfile \
    -t lifeos-postgres:phase1-candidate infrastructure/docker
trivy image --scanners vuln --severity HIGH,CRITICAL --exit-code 1 \
    lifeos-postgres:phase1-candidate
```

Trivy 0.77.0 reported zero high or critical findings in the candidate, including the Alpine packages and `gosu`. The scanned Linux amd64 image was `sha256:40a7fac9f7979c418f4e45d79a8782a6a1fd07674c6873e72a7c9801378f0dd6`. The same scan found zero high or critical findings on the `3cb0ccd` backend and gateway.

On 2026-12-19 the exact scanned candidate restored the synthetic Debian archive into a fresh, isolated volume. The `3cb0ccd` backend upgraded the schema from 14 to 15. API checks verified Reading Tracker record access, workspace isolation and private feedback visibility. Chromium signed in and reopened the restored book. Restore and verification took 137 seconds, including service startup. The disposable containers and volume were removed.

At the end of the December 19 rehearsal, production was still on the Debian image. The subsequent [schema 16 cutover](#upgrade-to-configurable-roles-and-schema-16) moved production to the patched image with a separate volume and retained the original for recovery.

### Upgrade to configurable roles and schema 16

Rehearse the image set with a synthetic copy of schema 15. Record the exact backend, gateway and PostgreSQL image IDs and scan results. Use the same image IDs for the cutover. Confirm operator approval for the downtime and recovery plan. For this release, the operator approved proceeding with a verified local PostgreSQL dump and retention of the original PostgreSQL volume while off-host recovery is pending.

The 2026-12-20 candidate uses the following local image IDs. Trivy reported zero high or critical findings against the cached vulnerability database dated 2026-12-18 UTC. The Alpine scanner warned that its EOL metadata lacked the PostgreSQL candidate's Alpine 3.25 release.

| Image | ID |
|---|---|
| `lifeos-backend:9f87663` | `sha256:a83419a18e78318d3c4ebf5bde8b08276847b7fe1292d0aa8517214fbe380578` |
| `lifeos-gateway:9f87663` | `sha256:20c914b7c9c4edcb9cb70e8c7f9cb6d8696f47094735fb378f76cf1c7dcbd3a9` |
| `lifeos-postgres:phase1-candidate` | `sha256:40a7fac9f7979c418f4e45d79a8782a6a1fd07674c6873e72a7c9801378f0dd6` |

1. Save a protected copy of the production environment and record the running image IDs, original PostgreSQL volume and current schema. Prepare a separate staging environment with the production secrets, bootstrap disabled, the verified application tag in `LIFEOS_IMAGE_TAG`, the patched `LIFEOS_POSTGRES_IMAGE` and a new, empty `LIFEOS_POSTGRES_VOLUME`. Set `LIFEOS_INGRESS_DIRECTORY` to a second private directory with the required ownership and permissions. The live Nginx vhost continues to point at the original socket directory. Validate the staged environment with `LIFEOS_PRODUCTION_ENV=STAGE_ENV ./scripts/deploy.sh --check`.
2. Stop the live gateway and backend to drain writes. With the original PostgreSQL container still running, take a fresh backup using the original environment and `scripts/backup.sh`. Verify the companion checksum and retain both files. Stop the original database container. Keep its volume and the old environment.
3. Use `docker compose -p lifeos-prod --env-file STAGE_ENV -f compose.yaml up -d --no-build --pull never --wait postgres` to initialize the new volume. Use that same Compose configuration with `exec -T postgres pg_restore --exit-on-error -U lifeos -d lifeos` and stream in the verified archive. Start the backend and gateway with the staging configuration. Confirm their image IDs, schema 16, health, scoped access and backup operation through the private socket. Keep public traffic on the old socket until validation passes.
4. Before opening public traffic, rollback is available by stopping the staged services and starting the original configuration and volume with `--no-build --pull never --wait`. If validation passes, set the candidate environment's ingress directory back to the live path, install the new environment and recreate the gateway with the approved configuration. Run the HTTPS and container health checks, verify backup scheduling and record the new image IDs and volume.

After the new socket starts accepting production writes, the old volume represents the pre-cutover snapshot. A recovery plan at that point must preserve new records, role definitions and assignments before reverting database or application versions.

Production opened on schema 16 at 11:11 IST on 2026-12-20. The cutover took 75 seconds. The dedicated destination volume, restored data counts, application and Nginx health, HTTPS and absence of published service ports passed verification. The original volume and verified pre-cutover database dump were retained. A new database dump from the patched instance passed checksum and full decode. The regular database-only backup service also ran successfully against the patched instance and remains scheduled daily at 03:30 IST.

## 2. Rehearse in isolation

- [x] Build production images and start a separate Compose project with disposable secrets and synthetic data. Verify Flyway on fresh PostgreSQL and restart persistence.
- [x] Test administrator setup, invitations, login, revocation, recovery and two-user isolation. Publish Reading Tracker, create and reopen a record, and verify private feedback visibility. Add coverage where existing suites leave gaps.
- [x] Back up the rehearsal database, restore into a separate database and verify records and permissions. Document recovery commands and elapsed time. Require a tested recovery plan before any destructive migration.

The rehearsal used the production Compose images, a private Unix socket and synthetic accounts. A backend restart preserved sessions and data. The restored database passed the record and feedback access checks through the gateway. See the [restore rehearsal commands](RESTORE_REHEARSAL.md).

The Phase 2 rerun used the gateway from `3d42f4a` and the existing PostgreSQL 18.7 base. All 14 migrations and the live API workflow passed. Chromium signed in, saved a book, and reopened it after a reload. The backup restored into a second PostgreSQL instance with its own volume, where API access restrictions and the browser-created record passed again. Restart verification took 36 seconds. Recovery instance startup, restore, and API and browser verification took 58 seconds. A later cold restart of the restored project confirmed all 14 migrations, no published container ports, API access controls, and a fresh Chromium sign-in with the restored book visible. Both projects were stopped.

An additional isolated rehearsal restored the Debian synthetic backup into the scanned PostgreSQL 18.7 Alpine image. The restore and API and Chromium checks took 72 seconds. All 14 migrations were present, a second account was denied access, and Chromium reopened the saved book. This tested a logical restore with synthetic data. The Alpine candidate still has one critical and 33 high package findings and has no production approval. The isolated stack was stopped, and production smoke checks passed before and after the rehearsal.

On 2026-12-18 a fresh rehearsal matched all three running image IDs for release `147d918`. It checked all 14 migrations, rejected reused invitations and reset codes, and denied release self-approval. Restart and API verification took 37 seconds. The rehearsal used `scripts/backup.sh` to archive synthetic data after a Chromium save and reload. Restoring to a fresh PostgreSQL instance on the same host and verifying sign-in, records and access controls took 60 seconds. Both temporary stacks stopped. Production smoke checks passed before and after the run.

## 3. Prepare the VPS with operator approval

- [x] Confirm the target VPS, capacity, existing services and hostname. Obtain approval for host changes. The operator approved using `akash-app.duckdns.org` for LifeOS.
- [x] Verify DNS, TLS renewal, private socket permissions, external secret files and the release tag. Save the prior Nginx configuration.
- [x] Validate Nginx, run `./scripts/deploy.sh --check` and verify the existing installation with `./scripts/health-check.sh`. Release `147d918` passed these checks on 2026-12-18.
- [x] Install the production backup service, enable the daily timer and check the first archive. The manual service run on 2026-12-18 passed full archive decoding and SHA-256 verification. The timer is enabled for 03:30 IST daily.
- [ ] Configure off-host storage, retention and failure alerts. Verify retrieval and restore from the remote copy.

The local backup script produced a private synthetic archive and SHA-256 checksum. Both the checksum and PostgreSQL rejected a truncated copy. A restore of the intact archive reproduced record, feedback and role assignment counts. [VPS backup setup](VPS_DEPLOYMENT.md#database-backups).

## 4. Launch and verify

Preflight passed for the local release tag `147d918`, which combines the tested patched gateway with the unchanged backend and PostgreSQL images. The production database remains on its existing volume. The operator requested startup with the open items documented. Release `147d918` passed the public HTTPS smoke checks. PostgreSQL image findings and off-host backups remain open.

- [x] With deployment authorization, run ./scripts/deploy.sh --apply and ./scripts/health-check.sh. Verify container health and review startup logs for migration errors.
- [x] Confirm first admin creation, service health and host network bindings. Check existing sites still work.
- [x] Confirm the operator can sign in to the first admin account.
- [x] Confirm private password storage and obtain approval to retire the bootstrap secret. Clear both bootstrap settings and verify they are empty in the running backend.
- [x] From an external network verify HTTPS, redirect, blocked management paths and no direct public database or backend ports. [GitHub-hosted check](https://github.com/Akash005Vengai/MyApp/actions/runs/50613944387)
- [ ] Verify Reading Tracker save and reload from a signed-in external browser.
- [x] Monitor errors, restarts, disk and backup completion through the first backup cycle. Record the public URL and results before declaring the release verified.

On 2026-12-18 the VPS checks passed for [LifeOS](https://akash-app.duckdns.org/). All three containers were healthy with zero restarts. All 14 migrations succeeded. The logs showed no startup errors. The default HTTP site returned 200. Ports 8090 and 9090 had no host listeners and 5432 listened only on loopback. Chromium loaded both sign-in forms and reset screens and reloaded both portals. The manual backup checksum passed again with 9 GiB available. The first scheduled backup is due on 2026-12-19 at 03:30 IST.

On 2026-12-19 the operator confirmed successful sign-in. The first automatic backup ran from 03:30:00 to 03:30:02 IST. The 63,629-byte archive passed independent SHA-256 verification and full decoding. Both files were root-owned with mode 0600. The VPS had 8.4 GiB free. All three containers had zero restarts and their logs and the LifeOS edge log showed no errors during the review window. Deployment preflight and HTTPS checks passed. The next run is scheduled for 2026-12-20 at 03:30 IST.

Run `./scripts/health-check.sh --public akash-app.duckdns.org` from a separate network with Bash, curl and Python 3. This mode checks web routes and verifies that direct connections to ports 5432, 8090 and 9090 fail on each resolved address. It needs no production secrets. On 2026-12-19 the VPS passed these checks. The external web tool could not reach the domain. Independent external verification remains pending.

On 2026-12-19 the operator approved retiring bootstrap after signing in. Only the backend was recreated, using the same `147d918` image. Both bootstrap settings were empty in the running service. After health checks passed, the bootstrap password file was emptied and verified at zero bytes on the host and in the container. Compose still requires the empty file. The active admin's credential timestamp and authentication version stayed unchanged. Production preflight and HTTP and HTTPS checks passed again after cleanup.

### Publish Reading Tracker with independent review

On 2026-12-19 the operator retained independent review. Production had one reviewer and no Reading Tracker definition. A rehearsal on a fresh PostgreSQL instance with release `147d918` passed all 14 migrations. The submission script rejected a reader account and repeat submissions. The backend denied self-approval and premature publication. A separate reviewer approved and published version 1. Chromium saved a book and reopened it after reload with all four fields intact. The isolated stack and volume were removed and production health checks passed.

1. In Admin Studio, invite a trusted collaborator. After they accept, assign the role they need in **Accounts → View accounts**. See the [designated publisher workflow](#designated-publisher) for the current publishing and review permissions.
2. In [Admin Studio](https://akash-app.duckdns.org/admin), choose **Module Studio → Preview Reading Tracker**. Try a sample book, then choose **Save as draft → Submit for review**. Sample books stay in the browser. If the module already exists, open `reading_tracker` in Module Studio to resume an existing draft or check Releases for its status. The private terminal command `python3 scripts/submit-reading-tracker.py akash-app.duckdns.org` uses the same [four-field definition](../../packages/configuration-schemas/examples/reading-tracker.json).
3. The reviewer opens **Admin Studio → Releases**, enters `reading_tracker`, chooses **Load releases** and checks **Submitted definition**. If correct, choose **Approve → Save review**. The publisher then chooses **Apply release**.
4. In an external browser, open **User portal → View modules → Reading Tracker → New record**. Save a book, reload, reopen the module and select **View records → Edit**. Verify the title, date finished, page count and reading status.

### Gateway update on 2026-12-19

The operator approved deploying gateway `83261b6`. The production build, 3 unit tests, 19 Chromium tests, npm audit and Nginx validation passed. Trivy reported zero high or critical findings for this gateway. In a separate Compose project with PostgreSQL, Chromium verified template submission, duplicate protection, rejection of self-approval, independent approval and publication, and reopening a saved book with all four fields. The rehearsal stack and volume were removed.

The live gateway passed HTTP and HTTPS checks and served the tested JavaScript and CSS byte for byte. The shared deployment tag is `83261b6`. The unchanged backend image was tagged for that release. Its original container still runs under `147d918` and the database container was preserved. Production Reading Tracker submission and independent review still require signed-in users.

### Designated publisher

The operator requested that only their Super Admin account publish or roll back modules. The backend checks the global publishing permission and, when set, the account in `LIFEOS_MODULE_PUBLISHER_EMAIL`. Set this value to the active publishing Super Admin in the production environment. With an empty value, publishing is available to Super Admins.

After deploying the permission change, grant **Module Developer** in **Admin Studio → Accounts** to admins who should create, edit and submit drafts. The designated publisher can independently approve and publish drafts they did not contribute to. If the publisher helped create or submit a draft, a separate **Release Reviewer** can approve it. The role keeps its existing API code `RELEASE_ADMIN` and has review permissions. The designated publisher then applies the approved release.

The operator can enable solo approval with `LIFEOS_ALLOW_SOLO_RELEASE_APPROVAL=true` in the Compose environment. The setting permits a contributed draft to be approved by the account that has both review permission and the authority to publish it. With a designated publisher configured, that account can save its own review and then apply the release. Solo approval is recorded in release history and the audit log. The setting defaults to false.

Release `3cb0ccd` passed backend and frontend builds and tests. Real PostgreSQL upgraded from schema 14 to 15 and confirmed that the designated account could publish and the other tested accounts received HTTP 403. Trivy found zero high or critical findings in the backend and gateway, and Nginx validation passed.

On 2026-12-19 the operator authorized the deployment. A production backup passed archive decoding and independent checksum verification. The new backend and gateway are healthy on `3cb0ccd` and the existing PostgreSQL container stayed in place. Flyway migration 15, the configured publisher, and the live developer, reviewer and publisher grants were verified. Deployment preflight and HTTPS checks passed. Reading Tracker version 1 is in review. The publisher contributed to the draft, and there is currently no other active release reviewer.

If startup or smoke checks fail, confirm gateway and backend stopped. For later failures, obtain operator approval to withdraw the new route and stop those services. Preserve the database volume and logs. Validate Nginx before reloading any reverted configuration. Diagnose in isolation and repeat failed checks before retrying. Never assume stopping containers reverses migrations.
