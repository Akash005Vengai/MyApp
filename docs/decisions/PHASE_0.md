# Proposed decisions for approval

| Decision | Recommended default | Approval or input |
|---|---|---|
| ADR-001 Architecture | Modular monolith, PostgreSQL-backed state, stable configuration contracts and phased PWA then Expo | Approve design and delivery order including early private feedback |
| ADR-002 Isolation | Dedicated PostgreSQL 18 volume, explicit service-level scope, global roles independent of private details | Approve data ownership model and dedicated database |
| ADR-003 Hosting | Existing Nginx if viable, independent hostname and loopback upstream with a new Compose project | The owner confirmed the target VPS. Verify domain control, the site and active services from an authorized host session. Approve actual proxy, DNS, privileged software or firewall changes separately |
| ADR-004 Publishing | Separation of duties by default. Explicit audited solo publish policy for the first administrator when approved | Choose solo policy or provision a second release approver |
| ADR-005 Recovery | Encrypted off-host backups, proposed 24-hour RPO, four-hour RTO and 7/4/3 retention | Choose backup destination, key custodians and acceptable recovery targets |
| ADR-006 Notifications | Copyable one-time invites through a trusted channel initially. Operator-managed recovery until approved SMTP is available | Approve initial approach and future outbound email provider if desired |
| ADR-007 Repository | Use existing authoritative repository if available and preserve its history | Supply or enable writable Git metadata and confirm intended repository |
| ADR-008 Dependency baseline | Verify proposed pins in clean builds and use stable compatible patches | Approve baseline and any JUnit-major exception identified by resolution |

## Risk register

| Risk | Impact | Mitigation and owner |
|---|---|---|
| Sandbox obscures active ports, services, firewall and backup jobs | Outage or unintended exposure | Operator verifies live inventory before change |
| Existing PersonalLifeOS service or data ownership unknown | Deployment collision or data loss | Operator identifies site/deployment and verifies independent target resources |
| PostgreSQL 14 is upstream EOL | Existing service maintenance risk | Operator reviews existing workload separately and plans approved upgrade if needed. LifeOS uses PostgreSQL 18. [PostgreSQL release notice](https://www.postgresql.org/about/news/postgresql-187-1712-1616-1520-1425-and-19-rc-2-released-3442/) |
| One CPU and less than 2 GiB RAM observed | Saturation, slow backups | Build off host, bound concurrency, size from measured load and adjust capacity if needed |
| Schema evolution breaks old records | Inaccessible data or unsafe rollback | Stable field IDs, additive first release, compatibility gates and migration rehearsal |
| Role or workflow mistakes reveal personal data | Confidentiality loss | Defense in depth, negative integration tests and per-action worker authorization |
| Unknown backup and capacity policy | Recovery loss or disk exhaustion | Approve encrypted off-host destination, forecast growth, monitor capacity and test recovery |
| Wide scope for one developer | Delayed or unmaintainable core | Keep first slice narrow, sequence extension work and enforce acceptance gates |

Phase 1 implementation requires explicit architecture and environment-plan approval. Production operations require the relevant additional authorization and validation.
