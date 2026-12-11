# LifeOS contributor instructions

Read PROJECT_STATUS.md, this file and relevant architecture documentation first. Inspect existing code and dependencies, state the acceptance criteria and outline the increment before editing.

Keep changes small. Enforce authorization, transaction boundaries and domain invariants in the backend. Use Flyway for database evolution. Keep secrets and production data out of Git and tests. Preserve compatibility and use real PostgreSQL for migration and isolation tests.

Run relevant tests, build and security checks. Record actual results, remaining risks and deployment status. Update the status and roadmap. Use meaningful commits when Git is available. Obtain authorization before pushing or performing privileged, security-sensitive or destructive VPS changes. Require a tested recovery plan for destructive migrations.
