# Planned REST contract

Use JSON and OpenAPI 3.1 under /api/v1. Admin paths enforce capability checks. User record paths explicitly include workspace ID. Web uses a same-origin cookie and sends the CSRF token on unsafe methods. Typed clients derive from the published OpenAPI contract and shared configuration schemas.

| Operations | Proposed paths |
|---|---|
| CSRF, sessions and account | GET /auth/csrf, POST /auth/login, /auth/logout, /auth/invitations/redeem, /auth/password/reset, /auth/password/change, GET /me, GET /me/sessions, DELETE /me/sessions/{id} |
| Invitations and memberships | POST /admin/invitations, GET /workspaces, workspace member management in later increments |
| User module discovery | GET /workspaces/{workspaceId}/modules and /workspaces/{workspaceId}/modules/{key}/configuration |
| Records | GET/POST /workspaces/{workspaceId}/modules/{key}/records, GET/PATCH/DELETE at /{id}, POST /{id}/restore |
| Admin configuration | GET/POST /admin/modules, POST /admin/modules/{id}/versions, GET/PATCH /admin/modules/{id}/versions/{version}, POST at /validate and /preview under the version |
| Releases | GET/POST /admin/releases, POST /admin/releases/{id}/{submit,approve,publish,rollback} |
| Feedback | GET/POST /feedback, GET /feedback/{id}, POST /feedback/{id}/comments, PATCH /admin/feedback/{id} with assignment and status transition |
| Operations | GET /admin/audit-events, GET /admin/system/health and later GET /notifications |

Use 201 with Location on create and 204 on successful archive/logout. Return RFC 9457 Problem Details with stable type/code, status, requestId and optional fieldErrors keyed by stable field ID. Use 400 for malformed requests, 401 for absent/invalid identity, 403 for denied known capabilities, 404 for inaccessible private resources, 409 for domain conflicts, 412 for stale ETags, 422 for validation and 428 for required missing preconditions. [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457)

Use opaque ETags with If-Match for draft and record writes. Cap pages at 100. Initial records pagination uses a stable sort and an opaque cursor bound to filters and workspace. Later export/import and workflow endpoints use scoped idempotency keys with payload digest and persisted result. Include a server-generated request ID and redact secrets from logs. Consistent archive/restoration and capability-filtered responses should be contract tested before client releases.

## Custom roles

Role definition endpoints require `role.manage`. Writes require CSRF protection and create audit events.

| Route | Input and result |
|---|---|
| `GET /api/v1/admin/roles` | Returns `roles`, `globalPermissions` and `workspacePermissions` |
| `POST /api/v1/admin/roles` | JSON `code`, `name`, `scope` (`GLOBAL` or `WORKSPACE`) and `permissions`. Returns 201 with the definition and revision |
| `PUT /api/v1/admin/roles/{id}` | JSON `revision`, `name` and `permissions`. Returns 200 with the saved definition |
| `DELETE /api/v1/admin/roles/{id}?revision={revision}` | Deletes an unassigned custom role and returns 204 |
| `GET /api/v1/workspaces/{id}/member-roles` | Returns custom workspace role codes and names to the owner. Delegated managers receive an empty list |

Custom codes start with `CUSTOM_` followed by 1–41 uppercase letters, digits or underscores, starting with a letter. Scope and code are immutable. Invalid permissions or assignment scopes return 400. A duplicate code, stale revision or deletion of an assigned role returns 409. Only workspace owners can assign custom workspace roles through the member endpoint.

## Release submission retries

Submitting the same current proposal again returns its existing pending or usable approved release and ID with HTTP 201. If solo approval has since been disabled, resubmission replaces the earlier solo approval with a fresh review. Applying a release supersedes other open proposals for the module. The release list excludes superseded entries. Their records and audit history are retained, and review or apply requests for them return 409.

## Archived records and restoration

Use `GET /api/v1/workspaces/{workspaceId}/modules/{key}/records?archived=true` to page through your own archived records in a workspace where you can write records. The existing `limit` and `after` parameters apply. Send `POST /{key}/records/{id}/restore` under the same workspace and module scope with the archived record's current `revision` and a `links` object if the published definition requires targets. Each relationship key maps to a list of active target record IDs.

Restoration checks ownership, validates the saved values against the published definition, and returns HTTP 200 with the active record and its new revision. Required links and the record are restored in one transaction. A stale archived revision returns 409. A missing, foreign, or already active record returns 404. An incomplete required link selection returns 422.
