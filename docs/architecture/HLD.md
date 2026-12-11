# High-level design

A Spring Boot modular monolith owns identity, workspace policies, configuration, records, feedback, release publishing, auditing and eventually finance, workflows and reporting. A React application has separate User and Admin Studio layouts and permission-aware navigation. Both consume a versioned REST API. The PWA caches the public application shell only. Native clients reuse contracts once stable. Deployment and all sequence diagrams are in [SYSTEM_DIAGRAMS.md](SYSTEM_DIAGRAMS.md).

## Boundaries and runtime

- Identity validates credentials and sessions. Authorization evaluates scoped permissions. Data access requires the active principal, workspace membership and resource policy. Configuration publishing powers the UI without granting private data access.
- Configuration owns draft and immutable version definitions. Release management atomically changes the active release reference. A release manifest pins all dependencies. Record operations capture an applicable module version under a shared publication lock, and publishing takes the exclusive lock for the short final check and pointer update.
- Generic records use PostgreSQL JSONB keyed by stable field ID. Ledger and other specialized invariants live in dedicated domain code with typed relational persistence. Clients use registry-rendered forms and tables from versioned configuration contracts.
- Persistent jobs and outbox events share the monolith database. Private files live on a local mounted volume accessed through authenticated handlers. The deployment uses one API process and one database instance.
- Initial extension points are registry field types, approved component types and specialized module operations. Add rules, workflow actions and integration adapters as supported capabilities mature.

## Repository layout

```text
backend/                 Maven Wrapper and com.lifeos capability packages
frontend/                React User and Admin portals and PWA
mobile/                  Expo application in Phase 12
packages/api-contracts/  Versioned OpenAPI and generated client types
packages/configuration-schemas/  JSON Schema and fixtures
packages/shared-types/   Types shared between clients when needed
infrastructure/          Docker, proxy, backup and monitoring
scripts/                 Deploy, health, rollback, backup and restore
docs/                    Requirements, design, operations and guides
tests/                   Cross-client acceptance and recovery scenarios
compose.yaml             Production service definitions
compose.dev.yaml         Local development overrides
.env.example             Names and non-secret examples
```

See [stack pins](STACK.md), [LLD](LLD.md), [VPS plan](../deployment/VPS_DEPLOYMENT.md) and [data model](../database/ERD.md).
