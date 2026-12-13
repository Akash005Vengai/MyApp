# LifeOS first production release

Proposed scope is the current Reading Tracker workflow, including sign-in, workspace isolation, module publishing and private feedback. Confirm this scope before launch. Use the [VPS runbook](VPS_DEPLOYMENT.md) for host configuration. Record the commit, image tag, test results and operator decisions in PROJECT_STATUS.md without secrets. Stop at any failed check.

## 1. Produce a reproducible candidate

- [ ] Use a build environment with Java 21, Node from frontend/.nvmrc (24.24.0), Maven and npm registry access and authorized Docker access. The deployment host also needs these because the first installation reruns verification.
- [ ] Resolve dependencies, review and commit frontend/package-lock.json and all required source, scripts and deployment files. Check for secrets and exclude production configuration. Obtain approval before pushing.
- [ ] From a clean checkout run ./scripts/verify.sh. Require Maven verification, ArchUnit, real PostgreSQL tests, npm clean install, high severity audit, frontend tests, production build and Chromium tests to pass. Check for skipped suites. Review backend dependencies and built images for vulnerabilities and resolve release blockers.

## 2. Rehearse in isolation

- [x] Build production images and start a separate Compose project with disposable secrets and synthetic data. Verify Flyway on fresh PostgreSQL and restart persistence.
- [x] Test administrator setup, invitations, login, revocation, recovery and two-user isolation. Publish Reading Tracker, create and reopen a record, and verify private feedback visibility. Add coverage where existing suites leave gaps.
- [x] Back up the rehearsal database, restore into a separate database and verify records and permissions. Document recovery commands and elapsed time. Require a tested recovery plan before any destructive migration.

The rehearsal used the production Compose images, a private Unix socket and synthetic accounts. A backend restart preserved sessions and data. The restored database passed the record and feedback access checks through the gateway. See the [restore rehearsal commands](RESTORE_REHEARSAL.md).

## 3. Prepare the VPS with operator approval

- [ ] Confirm the target VPS, capacity, existing services and a dedicated hostname. Leave the legacy site untouched. Obtain approval for privileged or security-sensitive changes, including Docker access, DNS, certificates, secrets and Nginx.
- [ ] Follow the runbook for DNS, TLS renewal, private socket permissions, external secret files and .env.production with a unique release tag. Save the prior Nginx configuration. Configure scheduled backups and alerts.
- [ ] Validate Nginx and run ./scripts/deploy.sh --check. Confirm the release matches the tested commit and no LifeOS installation is already running. An existing installation requires a separate upgrade plan.

## 4. Launch and verify

- [ ] With deployment authorization, run ./scripts/deploy.sh --apply and ./scripts/health-check.sh. Verify container health and review startup logs for migration errors.
- [ ] Retire bootstrap credentials after first admin creation and verify bootstrap is disabled in the running service. From an external network verify HTTPS, redirect, sign-in, a Reading Tracker save and reload, blocked management paths and no direct public database or backend ports. Check existing sites still work.
- [ ] Monitor errors, restarts, disk and backup completion through the first backup cycle. Record the public URL and results before declaring the release verified.

If startup or smoke checks fail, confirm gateway and backend stopped. For later failures, obtain operator approval to withdraw the new route and stop those services. Preserve the database volume and logs. Validate Nginx before reloading any reverted configuration. Diagnose in isolation and repeat failed checks before retrying. Never assume stopping containers reverses migrations.
