# Implementation backlog

**Phase 7 started.** The User portal has a personal ledger for accounts, income, expenses, and same-currency transfers. Reversals, budgets, reports, savings, loans, recurring transactions, and finance import and export remain open. [Verification and deployment status](PROJECT_STATUS.md#phase-7-personal-ledger--2026-12-22)

**Phase 6 started.** Module Studio can export saved definitions and validate configuration files before loading them into the draft editor. Component, page and dashboard builders, theming, and typed rules with simulation remain open. [Verification and deployment status](PROJECT_STATUS.md#phase-6-configuration-import-and-export--2026-12-22)

**December 22 verification.** Phases 3–5 passed a clean rebuild, all 38 tests, and the packaged PWA checks through an isolated Nginx gateway. Production deployment remains pending. [Verification results](PROJECT_STATUS.md#phases-35-verification-rerun--2026-12-22)

**Phase 5 passed local acceptance.** Search and typed filters respect record visibility, the module preference is saved per device, and the PWA passed installability and offline-cache checks. The two-reader feedback-to-publication walkthrough passed with the same build artifacts. [Verification and deployment status](PROJECT_STATUS.md#phases-35-local-acceptance--2026-12-21)

**Phase 4 passed local acceptance.** Module Studio configures module navigation and compares a saved draft with the active version. The live walkthrough covered creation, stale draft rejection, review, publication, and compatible rollback. [Verification](PROJECT_STATUS.md#phases-35-local-acceptance--2026-12-21)

**Phase 3 passed local acceptance.** Record owners can archive and restore their records through the API and User portal. Published record and field visibility is enforced across direct access, search, filters, and relationships. [Verification](PROJECT_STATUS.md#phases-35-local-acceptance--2026-12-21)

**Release submission retries.** Production reuses repeat submissions and filters superseded entries while retaining their history. Reading Tracker version 1 is active. [Deployment verification](PROJECT_STATUS.md#duplicate-release-submissions--2026-12-21)

**Solo release approval.** Production now permits the designated publishing Super Admin to approve and apply their own release. Solo approvals are audited. The Reading Tracker walkthrough can proceed after the publisher applies the existing release. [Production status](PROJECT_STATUS.md#solo-release-approval-in-production--2026-12-20)

**Phases 1–2 deployed.** Hosted CI passed, and production is running `9f87663` on patched PostgreSQL with schema 16. The cutover retained the original schema 15 volume and a verified database-only backup. The external ingress check passed from a GitHub-hosted runner. Off-host recovery and the signed-in production Reading Tracker walkthrough remain open. [Hosted run](https://github.com/Akash005Vengai/MyApp/actions/runs/50586844375) · [Deployment record](PROJECT_STATUS.md#schema-16-production-deployment--2026-12-20)

**December 20 implementation checkpoint.** F01 passed local verification. F02 passed its local checks. The hosted CI gate remains open because the operator chose local verification. I01 and I02 passed their local acceptance tests. Phase 2 includes configurable global and shared workspace roles, with audited definitions, scope-aware assignment and tested session revocation. [Verification and deployment status](PROJECT_STATUS.md#implementation-phases-12--2026-12-20)

**Phase 1 closeout.** F01 development Compose started successfully. F02 local checks passed from a clean export with 11 backend, 3 frontend and 19 Chromium tests. The hosted workflow run needs an approved branch push. The patched PostgreSQL candidate passed its high and critical vulnerability scan and the synthetic restore rehearsal through schema 15. Production still needs an approved cutover. [Candidate and cutover details](docs/deployment/FIRST_RELEASE.md#patched-postgresql-candidate).

Each row depends on the earlier foundation it consumes. All items after Phase 0 await approval. First deliver the Reading Tracker vertical slice as one acceptance milestone across Phases 2–5, pulling a minimal private feedback increment forward from Phase 9.

| Phase / work item | Deliverables | Acceptance gate |
|---|---|---|
| 0 / P0 | Host inventory, SRS, designs, version baseline and decisions | Operator confirms target host, live inventory and initial design. Target host confirmed |
| 1 / F01 | Maven Wrapper, Java package boundaries, React strict build, PostgreSQL Compose dev and Flyway | Reproducible clean builds and migrations, health endpoint verified |
| 1 / F02 | CI build, formatting, dependency checks, ArchUnit, Testcontainers and browser harness | CI runs and records results from a clean checkout |
| 2 / I01 | Identity, bootstrap, invite, login/logout, session and personal workspace | Token reuse and deactivated sessions denied |
| 2 / I02 | Scoped RBAC, configurable role definitions, user and workspace management, audit, reset and throttling | Role separation, two-user authorization and revocation tests |
| 3 / C01 | Schemas, stable ID module versions, release pointer, workspace record API | Race, invalid config and invalid records covered with real database tests |
| 3 / C02 | Generic JSONB storage, archive/restore, pagination, fields and registered form/table rendering | Authorized CRUD and query work through API and UI |
| 4 / A01 | Module, Field, Form, Table and Navigation builders, draft preview/validation and comparison | Reading Tracker created by Admin Studio and stale edit rejected |
| 4 / A02 | Review/approve/publish, history and compatible rollback | Invalid or unauthorized publication blocked and compatible rollback exercised |
| 5 / U01 | Responsive portals, dynamic discovery, preferences, search/filtering and installable PWA | Fresh publish visible without deploy. Keyboard, narrow layout and cache tests |
| 5 / U02 | Private feedback create, track and review, then publish optional field | Full browser scenario passes with two invited users and unchanged deployed versions |
| 6 / C03 | Component/page/dashboard builders, theme, relationship builder, conditions, validation, calculations, safe rules, templates and import/export | Typed schemas, dependency checks and rule simulation tests |
| 7 / FIN | Accounts, transaction posting, transfers, budgets, reports, savings, loans, recurring and import/export | Ledger balance, currency precision, reversal and import deduplication tests |
| 8 / WF | Graph editor, persistent workflow execution, outbox, approvals, delays, retries, notifications and reminders | Restart recovery, duplicate effects and scoped execution tests |
| 9 / FB | Feedback assignments, statuses, duplicate links, comments, votes and roadmap alongside release approvals, flags and notes | Private feedback and configurable shared roadmap verified |
| 10 / MOD | Fitness plans and workouts, task/recurrence/calendar, study sessions and revision, project milestones, habits/goals/journal and other configured trackers | Module acceptance per SRS and authorized relationships |
| 11 / PROD | Security review, capacity tests, user/system ops, uploads, data export/deletion, deploy and recovery automation | HTTPS, private services, restart persistence, least privilege, verified restore and operator go-live authorization |
| 12 / MOBILE | Expo, secure native auth, dynamic navigation and forms, notifications | Device smoke tests and contract parity. Offline synchronization evaluated later |

## Mandatory test trace

- I02 and C02 cover cross-user isolation and Configuration Admin data denial.
- C01, A01 and A02 cover stale drafts, invalid configuration and unauthorized publication.
- C02 and U01 cover backend validation and runtime publication rendering.
- U02 covers feature requests and compatibility after adding fields.
- A02 covers compatible configuration rollback.
- FIN covers balanced transfers and reporting behavior.
- WF covers recovery without duplicate effects.
- PROD covers attachment ACLs and isolated backup restoration.

Add module-level unit tests, PostgreSQL migrations and integration tests, HTTP contract tests, schema and renderer tests, Playwright journeys and native smoke tests as the corresponding capabilities ship. Record actual execution. Treat unverified production checks as open.
