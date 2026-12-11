# Software Requirements Specification

## Product and actors

LifeOS serves invited individuals, friends and family through a same-origin Web User portal and a separate Admin Studio route tree. Web and installable PWA precede native mobile. The operator maintains one modular monolith. English, Asia/Kolkata, INR and configurable display preferences are the defaults. All stored instants are UTC and translations and units remain configurable.

| ID | Requirement | Acceptance |
|---|---|---|
| ID-1 | Invite-only identity with secure login/logout, one-time bootstrap, password reset/change, session revocation, account lifecycle, throttling, profiles and login history. Add optional TOTP/recovery codes | Expired and reused secrets fail. Revocation and deactivation invalidate access |
| AZ-1 | Private workspace per user and optional explicit shared membership. Multiple scoped roles, resource actions and field restrictions. Admin duties grant no data access by themselves | Integration tests exercise two independent users, shared roles, sensitive fields and configuration-only admins |
| CFG-1 | Admin Studio manages modules, pages, forms, views, navigation, dashboards, relationships, validations, rules, workflows and theme. Support preview, cloning, archive/restore, history, dependency checks, import/export, templates and ordered editing | Create Reading Tracker entirely in the UI. Unsupported types are rejected safely |
| CFG-2 | Immutable published versions, concurrent draft edit protection, review, approvals, atomic release, feature flags, comparison and compatible rollback | One stale draft write fails. Invalid or unauthorized releases never become active. A compatible earlier release can be restored |
| UI-1 | Declarative component registry and responsive forms/tables. Support configured filters, sorting and pagination with personal preferences. Later add composite, calendar, Kanban, timeline and report views | Desktop and narrow-screen keyboard workflows pass. Unknown components get safe fallback behavior |
| REC-1 | Generic authorized CRUD, archive/restore, query, revisions, import/export and relationships. Validate schema and business rules at ingress on all write paths | Invalid values, unauthorized fields and cross-workspace IDs are rejected. Adding an optional field preserves earlier records |
| RULE-1 | Typed and bounded expressions with simulation and approved lookups | Invalid operands or oversized expressions fail validation. Execution limits apply consistently |
| WF-1 | Visual persistent workflows with approvals, retry, delay, notifications, schedules and approved actions | Retry after interruption yields one effect. Workers obey current workspace permissions |
| FB-1 | Private feedback tracking, assignment, comments, status, metadata and release linking. Optional shared roadmap and votes | User submits and tracks a request. Support admin reviews it. Another user cannot read private content |
| FIN-1 | Specialized accounts, budgets and deterministic ledger-backed transfers, income, expenses, savings and loans, with reports and idempotent imports | Balanced postings and correct income/expense treatment for transfers, with controlled reversals |
| MOD-1 | Fitness, tasks, learning, projects and personal trackers using configuration where engine capabilities fit | Each module has an authorized user journey and appropriate domain invariants |
| OPS-1 | Self-hosted HTTPS, private storage/network, audited actions, monitoring and protected backup/restore | Isolated restore produces a working application and files. Public endpoints expose only authorized surfaces |
| MOB-1 | Expo native app with secure rotating credentials and shared configuration contracts | Native smoke tests cover auth, workspace selection and supported dynamic rendering |

## First vertical slice

Two users and a Super Admin are provisioned via bootstrap and separate invites. The admin creates Reading Tracker with text, date, integer and single-select fields and configures a form and table. They preview, validate and publish. User A signs in, discovers the module, and creates, edits and archives a record. User B receives an indistinguishable missing-resource response for User A's private record and sees no list result. User A submits a private feature request and tracks its review. The admin adds an optional field and publishes a second version. Verify both earlier and new records render and edit correctly. Compare deployed versions before and after to prove the changes required only configuration operations.

Defer bank synchronization, payments, mobile offline writes and arbitrary executable configuration. Phase 0 delivers plans only. The [backlog](../../ROADMAP.md) records acceptance gates and remaining features.
