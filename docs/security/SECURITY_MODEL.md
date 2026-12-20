# Proposed security model

## Identity

Use Spring Security with calibrated BCrypt or Argon2id parameters, single-use hashed invitation and reset tokens, binding to intended identity, throttling, generic login/reset failures and audit. Issue a bootstrap secret out of band, with short expiry and single-use transactional consumption. No default admin credentials. Rotate session ID at login and invalidate sessions on logout, password reset, account deactivation or device revocation. Use Secure, HttpOnly, host-only SameSite cookies, CSRF token checks and origin validation on browser mutations. Native later uses short-lived access tokens and hashed rotating refresh token families with replay detection and secure storage. [OWASP session guidance](https://cheatsheetseries.owasp.org/cheatsheets/Session_Management_Cheat_Sheet.html)

## Authorization

| Role | Default scope and capabilities |
|---|---|
| Super Admin | Bootstrap and global system administration with audited grants. Private workspace access follows the same policy as any principal |
| Configuration Admin | Module/page definitions and previews |
| Business Logic Admin | Rule/workflow drafts and simulations with synthetic input |
| Release Admin | Review, approve, publish and rollback |
| User Management Admin | Invitations, account lifecycle and expressly delegable role assignments |
| Support Admin | Feedback triage and permitted comments |
| Auditor | Sanitized audit information |
| Analyst | Approved reports under explicit workspace grants |
| User | Personal workspace and expressly granted shared operations |

Evaluate identity, live scope membership, action, ownership and field policy before query or mutation. Scope reads by workspace in repository predicates and pass scoped references through workers and file handlers. Apply identical policies to export, totals, search and reporting. Deny absent permissions. Role editing cannot widen the actor's delegable permission set or let them self-grant. Audit all role edits and memberships. Consider PostgreSQL RLS as a further guard after pooling, migrations and background context are proven.

Default to least privilege, same-origin and restrictive CSP. Block administrative actuator access at the edge. Use allowlisted DTOs, plain text output, parameter binding and renderers with vetted props. Use bounded uploads with generated storage keys, controlled content handling and authorization at download. Redact event payloads and sensitive operational metadata. Include user data export and controlled deletion in hardening.

Custom role changes share the account-administration lock. Workspace role assignment holds a shared lock on the definition while it writes membership. A definition change rejects edits to an actor's own permissions and deletion of a role with any assignments. Built-in roles retain their seeded permissions. Global custom roles can include only the operator's explicitly delegable global permissions. Role management, assisted recovery and publication remain reserved. Custom workspace roles grant workspace entry and optional record access within the assigned workspace. The workspace's record ownership checks still apply.
