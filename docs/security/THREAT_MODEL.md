# Threat model

Assets include private records, attachments, credentials, release manifests, audit history and backups. Trust boundaries include browser or mobile to HTTPS, proxy to API, API to database, worker action execution, and operator access to host and backups.

| Threat | Design control | Verification |
|---|---|---|
| Account takeover and invite replay | Adaptive hashing, throttling, session rotation, token expiry and one-use redemption | Test replay, lockout, revocation and anonymous error parity |
| Cross-workspace access and field leaks | Scoped predicates, action and field checks for all query, mutation, report and export paths | Seed independent tenants and exercise lists, IDs, filters, exports and attachments |
| Admin escalation | Distinct global vs workspace permissions, delegated grants and audit | Test Configuration Admin, Release Admin and role grant boundaries |
| Malicious configuration and write races | Immutable validated versions, signed-in admin checks, renderer registry and optimistic concurrency | Test invalid payloads, conflicting edits and incompatible release attempts |
| Browser script or forgery | CSP, encoding, same-origin session cookie, CSRF token and safe file behavior | Browser and security integration tests |
| Workflow replay or privilege drift | Reauthorize execution, bounded jobs and persisted effect keys | Retry after simulated interrupted completion and revoked membership |
| Integration misuse | Explicit destination policy, constrained egress and redirect/DNS checks before enabling outbound integrations | Test blocked destinations and policy enforcement |
| Resource exhaustion | Request, upload, query and expression limits, rate limits, quotas and disk alerts | Measure representative concurrent workloads and backup peaks |
| Host compromise, data loss or backup leakage | Privileged access separation, restricted secret files, encrypted off-host copies, verified restores | Isolated recovery and operational review |

Host operators and recovery key holders retain privileged access. Log and restrict these activities operationally. Establish retention, deletion windows and notification ownership before production use.
