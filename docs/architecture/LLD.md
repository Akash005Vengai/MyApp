# Low-level design

| Capability package | Public application interface | Persistence / boundaries |
|---|---|---|
| identity | Authenticate, invite, redeem, reset and revoke | Spring Security and JDBC-backed sessions. Invite redemption and personal workspace creation commit together |
| authorization, workspace | Resolve principal, membership and action policy | Global roles control global capability. Workspace assignments reference current members |
| configuration, module, form, page, validation | Save draft, check schema, resolve a pinned configuration | Stable module keys and field IDs, versioned JSON Schema 2020-12 and bounded validation |
| release | Submit, approve, publish and restore | Versioned manifest, policy checks, dependency verification and audit in one transaction |
| record, query, relationship | CRUD, authorized query and links | Scoped repository queries. JSONB attributes. Ledger operations use their own application service |
| feedback | Submit, list, comment and transition | Creator-scoped or support-scoped reads. Transition history and comments are separate rows |
| rule, workflow, scheduler, notification | Compile and simulate, enqueue and execute | Typed trees and finite DAGs. Postgres-backed jobs and outbox with retry leases |
| audit, attachment, system | Append events, stream permitted content and report safe health | Audit writes exclude values. File store accepts only generated opaque keys. System exposes aggregates |

For substantial packages use api/application/domain/infrastructure. Controllers consume DTOs and application ports. Spring transactions live at public use cases. Domain invariants stay in the domain model. ArchUnit forbids cycles, external use of module internals and controllers returning persistence types. Bootstrap wires adapters. Add capability packages only as they receive implementations.

## Configuration and records

Draft writes require an entity version and use compare-and-swap. Validation checks unique IDs and keys, supported types, allowed components, option references, length/size bounds and dependencies. Preview uses the same renderer with synthetic data. The slice supports TEXT, DATE, INTEGER and SINGLE_SELECT plus FORM and TABLE views. Store attributes by stable field ID. Keys and types remain stable across compatible releases. Adding optional fields, extending safe selections and relabeling are initial compatibility changes. Enforcing stricter constraints, removing fields/options or changing types requires an explicit data migration plan. Keep old versions available to decode older records.

Publish a manifest transactionally with a catalog-row lock, immutable snapshot, participation/approval checks and audit. Resolve dependencies against the candidate manifest. Unsafe changes require a coordinated migration with version and compatibility revalidation. No initial cross-user scan exposing data to admins. A compatible rollback creates a new release referencing previous immutable content and checks compatibility with records written since the earlier release.

On record write, acquire the shared publication lock, resolve published and stored schema, check workspace/module/record/field policy, normalize and validate, and update with a row-version predicate. Preserve hidden or unreadable fields during patch. An authorized restore revalidates against current rules. Use typed filter operands, allowlisted field paths, bound values, capped page size and stable ordering with a UUID tiebreaker. Apply field authorization to filtering, sorting, aggregations and exports. Start with B-tree scope indexes and add controlled measured JSONB indexes later.

## Rules, jobs and finance

Rule definitions are typed JSON expression nodes, compiled and validated before publish. Enforce depth, node count, collection and lookup limits plus execution budget. Serialize action parameters and execute only approved capabilities under current authorization.

Outbox writes commit with record changes. Workers claim bounded batches with row locking and leases, then use persisted step keys to deduplicate side effects. Retry transient errors with backoff and move exhausted work to operator review. External side effects require a provider idempotency key or a documented delivery/reconciliation contract. Approval/delay nodes persist state and resume after an approved event. Cap fan-out and trigger re-entry.

Finance posts balanced ledger entries in one transaction using BigDecimal and PostgreSQL NUMERIC. Verify balance per transaction and currency, enforce account workspace scope and use idempotency/import hashes. Exclude transfers from operating cash flow categories. Corrections create reversals. Configuration controls permitted presentation and operations.
