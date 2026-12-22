# Project status

## Phase 7 personal ledger — 2026-12-22

The first FIN increment adds **Personal ledger** to the User portal. Users can create accounts, post income and expenses, transfer between accounts in the same currency, and see account balances and the 50 most recent transactions. The API resolves the signed-in user's personal workspace and accepts decimal amounts as strings. `GET /api/v1/finance/ledger` reads the ledger. `POST /api/v1/finance/accounts` and `POST /api/v1/finance/transactions` use a `requestId` to make retries idempotent.

Flyway migration 19 adds accounts, transactions, and a postings view. Each transaction produces an equal positive and negative posting in one currency. The database constrains account references to the transaction's workspace and currency, and balances sum all posted entries. Audit events record successful operations with account or transaction IDs.

Both builds passed, along with 11 backend tests on PostgreSQL 18.7 through schema 19, 3 frontend unit tests, and 25 Chromium tests. The live two-reader walkthrough also passed. It created an account, posted income, checked the exact balance, and confirmed isolation from the second reader. PostgreSQL checks covered balanced postings, currency precision, foreign account IDs, transaction conflicts, and concurrent retries. The ledger was checked at phone and desktop widths. npm audit reported zero vulnerabilities.

The personal ledger is verified locally. Reversals, budgets, reports, savings, loans, recurring transactions, and import and export remain open. The last recorded production release is `540c698`.

## Phase 6 configuration import and export — 2026-12-22

The first C03 increment adds configuration files to Module Studio. A user with `module.configure` can download the open saved draft or the active published definition when there is no draft. The version 1 file contains the module key and definition. Import previews accept JSON up to 512 KiB, validate the definition on the server, and load it into the editor. Copying to a different module key retargets self-referencing relationships to that key.

Use `GET /api/v1/admin/modules/{key}/configuration` to download the file and `POST /api/v1/admin/modules/{key}/configuration/import-preview` with the raw JSON to get a validated definition. The editor saves that definition through the existing version and revision checks. Review, dependency checks, and publication follow the release workflow.

Both builds passed, along with 11 backend tests on PostgreSQL 18.7 through schema 18, 3 frontend unit tests, and 24 Chromium tests. The live Reading Tracker walkthrough also passed and downloaded and re-imported the published configuration into a new editor without creating a draft. Verification covered authorization, file size and format validation, round-trip settings, and revision checks. The import panel was checked at phone and desktop widths. npm audit reported zero vulnerabilities, and the cached Trivy scan reported zero high or critical findings in the backend JAR.

The configuration transfer increment is verified locally. Component, page and dashboard builders, theming, and typed rules with simulation remain open. The last recorded production release is `540c698`.

## Phases 3–5 verification rerun — 2026-12-22

A clean export of `2ca7293` passed both builds and all 38 tests. `scripts/verify.sh` passed 11 backend tests against PostgreSQL 18.7 through schema 18, 3 frontend unit tests, and 23 Chromium tests. `scripts/verify-live.sh` passed the two-reader Reading Tracker walkthrough and verified that the backend process and build fingerprints held through publication and rollback.

An isolated Nginx gateway served the built User portal with the expected manifest type and cache headers. Chromium reported zero installability errors and confirmed the public offline fallback and cache contents. npm audit reported zero vulnerabilities, and the cached Trivy scan reported zero high or critical findings in the backend JAR.

The production gateway and backend were observed healthy on `540c698`. Deployment of the Phase 3–5 build and a signed-in production HTTPS walkthrough remain pending.

## Phases 3–5 local acceptance — 2026-12-21

Phase 3 adds published settings for owner-only records and fields. Workspace roles still govern access to the module, and only record owners can write their records. The server applies visibility to record lists, details, search, exact filters, and relationship targets. Publication checks existing cross-owner links before enabling owner-only records, and rollback checks whether it would expose protected data. Older definitions retain their existing visibility defaults.

Phase 4 adds module navigation labels, order, and picker visibility to Module Studio and draft comparison. Phase 5 adds exact filters for published table fields and remembers the selected module per account and workspace on the current device. The PWA provides a standalone User portal with a public offline page. The service worker caches the offline page and stylesheet and lets record and session requests go to the network.

Both builds passed. Local verification passed 11 backend tests against PostgreSQL 18.7 through schema 18, 3 frontend unit tests, and 23 Chromium tests. Chromium reported zero PWA installability errors and the offline test verified the cache contents. Gateway configuration syntax passed. npm audit reported zero vulnerabilities, and the cached Trivy scan reported zero high or critical findings in the backend JAR.

The live Reading Tracker walkthrough passed with two separately invited readers and one designated test publisher on an isolated PostgreSQL database. It covered Module Studio creation, stale draft rejection, runtime discovery, archive and restore, private record and feedback isolation, publication and compatible rollback, and editing old and new records after an optional field was added. The backend process and build fingerprints were verified across the walkthrough. Run `scripts/verify-live.sh` after `scripts/verify.sh` to repeat it.

The last recorded production release is `540c698` on schema 17. Production rollout and signed-in HTTPS verification remain pending. Search performance in large workspaces has yet to be measured.

## Phase 5 record search — 2026-12-21

The first U01 increment adds **Search records** to the User portal for modules with text or select columns. The records API accepts an optional `q` of up to 120 characters and matches it as a case-insensitive substring in those published table columns before pagination. Search works in the active and archive views under their existing workspace and ownership rules.

Both builds passed locally, along with 11 backend tests on PostgreSQL 18.7 through schema 18, 3 frontend unit tests and 22 Chromium tests. The tests covered literal matching, visible columns, pagination, workspace and archive access, and keyboard search. The search controls were checked at phone and desktop widths. npm audit found zero vulnerabilities, and the cached Trivy scan found zero high or critical vulnerabilities in the backend JAR.

The last recorded production release is `540c698` on schema 17. Search performance on large workspaces, field filters, personal preferences, installable PWA support, and the full two-user feedback-to-publication walkthrough remain open.

## Phase 4 draft comparison — 2026-12-21

The first A01 increment adds **Compare with published version** in Admin Studio’s Module Studio. Open a saved draft to see changes to the module name, field definitions, form and table order, dependencies and record relationships. When another editor saves a newer revision, reopen the module before comparing it. `GET /api/v1/admin/modules/{key}/draft/comparison` requires `module.configure` and returns the saved draft and active version from the same catalog snapshot.

Local verification on PostgreSQL 18.7 through schema 18 passed all 11 backend tests, 3 frontend unit tests and 21 Chromium tests. Coverage includes draft access, first publication, newer saved revisions, and the comparison at narrow and desktop widths. Both builds passed. npm audit found zero vulnerabilities, and the cached Trivy scan found zero high or critical vulnerabilities in the backend JAR.

The navigation builder and full Phase 4 acceptance remain open. The last recorded production release is `540c698` on schema 17.

## Phase 3 archive and restoration — 2026-12-21

This C02 increment adds a paginated archive view and record restoration to the records API and User portal. Record owners need current workspace write permission. The backend checks the archived revision, validates saved values against the published definition, and restores the record and selected required links in one audited transaction. Migration 18 adds an index for archived records by workspace, owner, module and record ID.

Verification passed against PostgreSQL 18.7 through schema 18. Tests covered ownership and workspace boundaries, stale revisions, concurrent restore requests, recovery of saved values, and rollback when required links could not be restored. All 11 backend tests, 3 frontend unit tests and 20 Chromium tests passed. The frontend built, npm audit reported zero vulnerabilities, and the cached Trivy scan reported zero high or critical findings in the packaged backend JAR.

The increment is verified locally. The last recorded production release is `540c698` on schema 17. Configurable record and field-level permissions and the remaining C01 and C02 acceptance checks are open.

## Duplicate release submissions — 2026-12-21

Reading Tracker version 1 was active with a second, identical submission left in review. Release `540c698` reuses an existing pending or usable approved submission and excludes superseded entries from the release list. Migration 17 keeps the original release and audit records and enforces one open submission per proposal. Real PostgreSQL tests covered legacy duplicates, repeated submissions, the expiry of other open proposals after publication, and resubmission after solo approval is disabled. All 11 backend tests, 3 frontend unit tests and 20 Chromium tests passed. npm audit reported zero vulnerabilities. The cached Trivy scan reported zero high or critical findings in the tested backend image.

Production applied migration 17 in a 58-second app rollout after a verified database-only backup. PostgreSQL stayed running. Release and audit row counts matched, Reading Tracker version 1 stayed active, and its only non-superseded publication entry is the one already applied. HTTPS and container health checks passed.

## Solo release approval in production — 2026-12-20

The operator approved enabling solo approval for the designated publishing Super Admin. Release `86795f8` checks publication authority when a contributor reviews their own release. The opt-in setting records these approvals in release history and the audit log. The local PostgreSQL tests confirmed the designated publisher could approve and apply their own release, and denied self-approval for a Release Reviewer and a second Super Admin. All 11 backend tests, 3 frontend unit tests and 20 Chromium tests passed. npm audit returned zero vulnerabilities, and the cached Trivy scan of the new backend image reported zero high or critical findings.

Production deployed `86795f8` with solo approval enabled after a verified PostgreSQL-only backup. The app rollout took 58 seconds. HTTPS, service health and the scheduled backup timer passed verification. The same PostgreSQL container remained active on schema 16.

## Schema 16 production deployment — 2026-12-20

After hosted CI passed, the operator approved the maintenance window using local database recovery while off-host storage is pending. At 11:11 IST, LifeOS reopened on backend and gateway `9f87663` and patched PostgreSQL 18.7 Alpine. The cutover took 75 seconds. The fresh pre-cutover database dump passed checksum and full decode. Restored account, role-assignment, record and feedback counts matched, and Flyway applied migration 16.

HTTPS, Nginx validation, anonymous role-management denial, private service ports and container health passed. A post-restore database dump also passed checksum and full decode. The original schema 15 volume `lifeos-prod_postgres-data` and the pre-cutover dump are retained for recovery. A GitHub-hosted runner independently verified HTTPS, redirect, blocked management routes and the absence of direct public service ports. The database backup timer remains active. Off-host database backups, failure alerts and the signed-in production Reading Tracker walkthrough remain open. [External smoke check](https://github.com/Akash005Vengai/MyApp/actions/runs/50613944387)

The existing backup service ran successfully against the patched production database. Its 65,942-byte dump passed independent checksum and full decode. The schedule remains 03:30 IST daily for PostgreSQL only. The operator plans to upload the dumps to online storage later. A read-only release check found Reading Tracker in review with zero eligible independent reviewers.

## Phase 1 hosted CI — 2026-12-20

The operator approved a dedicated CI branch. The first hosted run rejected Java's four-part version string during setup. The workflow now requests Temurin 21 through `actions/setup-java@v5`. The runner resolved `21.0.13+2`. GitHub Actions passed both jobs for `ad20d0a`, including Compose volume selection, 11 backend tests, 3 frontend unit tests, 20 Chromium tests and the frontend production build. npm audit reported zero vulnerabilities. [Hosted run](https://github.com/Akash005Vengai/MyApp/actions/runs/50586844375)

## Phase 1–2 production candidate — 2026-12-20

Built the backend and gateway images from `9f87663`. Trivy reported zero high or critical findings across the exact application images and the patched PostgreSQL candidate using cached vulnerability data dated 2026-12-18 UTC. The scanner warned that its EOL metadata lacked Alpine 3.25. A local scan of the outgoing history reported zero secret findings. The [cutover runbook](docs/deployment/FIRST_RELEASE.md#upgrade-to-configurable-roles-and-schema-16) records the image IDs.

On isolated Compose projects, a checksum-verified synthetic Debian PostgreSQL backup restored to a new volume on the scanned Alpine image. Flyway upgraded schema 15 to 16. Account, role-assignment and record counts matched. Nginx validation, the absence of published ports, record and feedback isolation, Chromium sign-in, record reload, custom role creation and assignment, session revocation and a new backup passed in 100 seconds. Rollback restarted the original schema 15 stack and passed API checks in 59 seconds. A separate same-project test confirmed that Compose switched volumes and restored access to the original data when switched back.

The production Compose defaults still resolve to the existing database image and volume. A different image requires a separate restore volume in deployment preflight. Both the defaults and explicit override passed local checks, and the workflow now exercises those settings.

Production preflight, HTTPS, redirect and blocked internal port checks passed from the VPS. Release `3cb0ccd` on schema 15 was healthy. The December 20 scheduled backup succeeded and the 64,814-byte archive passed checksum and full decode. The host had 2.3 GiB free during rehearsal. Hosted CI, the approved database cutover, off-host storage and restore, retention, failure alerts and independent external verification remain open.

## Implementation Phases 1–2 — 2026-12-20

The operator chose local verification. Phase 1 passed the development Compose configuration and loopback database checks with PostgreSQL 18.7. The disposable project and volume were removed. The GitHub Actions run remains open.

Phase 2 adds configurable global and shared workspace roles in Admin Studio and assignment through Accounts and workspace member management. Flyway migration 16 preserves the existing role IDs, permission grants and assignments. Built-in roles retain their authority. Workspace owners assign custom workspace roles. Definition edits are revision-checked and audited, and global permission changes revoke affected sessions.

The PostgreSQL integration test upgraded schema 14 to 16 and checked existing sessions, role separation, cross-workspace denial, rejection of self-grants, revocation and stale role updates. The scope and binding decisions are recorded in the [admin guide](docs/admin-guide/ADMIN_GUIDE.md#manage-custom-roles).

From a clean export with these source changes, `scripts/verify.sh` passed 11 backend tests, 3 frontend unit tests, 20 Chromium tests and the production frontend build. npm audit reported zero vulnerabilities. Trivy with the cached vulnerability database reported zero high or critical findings in the packaged backend JAR. Git whitespace checks passed.

This increment is local. The last recorded production release is `3cb0ccd` on schema 15. The production PostgreSQL image cutover remains a separate, operator-approved first-release item.

## Phase 1 closeout — 2026-12-19

The development Compose configuration, example environment and editor settings are tracked in `2c0acfd`. The development database started and accepted connections on its loopback port. The disposable project and volume were removed. The workflow's whitespace and Compose validation commands passed locally. GitHub reported zero push and pull-request workflow runs for `cad3687`. A hosted run needs permission to push a CI branch.

A clean export of `cad3687` passed `scripts/verify.sh` with 11 backend tests, including ArchUnit and the PostgreSQL schema 14-to-15 upgrade, 3 frontend unit tests and 19 Chromium tests. The frontend production build passed and `npm audit` reported zero vulnerabilities.

The patched PostgreSQL 18.7 Alpine candidate and both `3cb0ccd` application images had zero high or critical findings in Trivy. A synthetic Debian archive restored into the scanned candidate and upgraded to schema 15. API checks passed for record access, workspace isolation and private feedback. Chromium reopened the restored record. Restore and verification took 137 seconds, including startup. The disposable restore project and volume were removed. Production still runs the Debian image, whose last recorded scan reported two critical and 115 high findings. The database cutover requires separate authorization. [Candidate build, scan and cutover](docs/deployment/FIRST_RELEASE.md#patched-postgresql-candidate).

| Item | Status |
|---|---|
| Current phase | Phase 0 design and environment discovery |
| Completed | Read-only workspace inspection, planning documents, proposed stack and traceable backlog |
| Work in progress | Target VPS confirmed by owner. Live host inventory and design review pending |
| Pending | Phase 1 and all application implementation |
| Known bugs | Application behavior is unevaluated because code is absent |
| Technical debt | None recorded. Resolve compatibility proofs and tenancy tests during foundation |
| Architectural decisions | Proposed modular monolith, same-origin sessions, workspace-scoped data, immutable release manifest, dedicated PostgreSQL |
| Blockers | Restricted live VPS inspection, missing writable Git metadata, architecture and environment approval pending |
| Latest test results | Relative Markdown links and code fence balance passed across 22 files. Mermaid rendering and application, security, deployment and restore tests have yet to run |
| Deployment status | Existing configuration observed. LifeOS deployment has yet to begin |
| Next recommended action | Verify the live VPS inventory from an authorized host session and review the Phase 0 approval decisions |
