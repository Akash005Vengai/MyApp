# Planned slice ERD

Logical core to be finalized by Flyway migration review. Additional table groups are introduced with their features.

```mermaid
erDiagram
  USERS ||--|| USER_CREDENTIALS : authenticates
  USERS ||--o{ USER_SESSIONS : holds
  USERS ||--o{ USER_INVITATIONS : issues
  USERS ||--o{ WORKSPACE_MEMBERS : joins
  USERS ||--o{ WORKSPACES : owns
  WORKSPACES ||--o{ WORKSPACE_MEMBERS : contains
  USERS ||--o{ USER_ROLE_ASSIGNMENTS : receives
  WORKSPACES o|--o{ USER_ROLE_ASSIGNMENTS : scopes
  ROLES ||--o{ USER_ROLE_ASSIGNMENTS : grants
  ROLES ||--o{ ROLE_PERMISSIONS : groups
  PERMISSIONS ||--o{ ROLE_PERMISSIONS : maps
  MODULES ||--o{ MODULE_VERSIONS : versions
  CONFIGURATION_RELEASES ||--o{ RELEASE_ITEMS : pins
  CONFIGURATION_RELEASES ||--o{ RELEASE_APPROVALS : reviews
  USERS ||--o{ RELEASE_APPROVALS : records
  MODULE_VERSIONS ||--o{ RELEASE_ITEMS : referenced_by
  CONFIGURATION_RELEASES o|--o| CONFIGURATION_CATALOG : active
  MODULE_VERSIONS ||--o{ RECORDS : interprets
  WORKSPACES ||--o{ RECORDS : contains
  USERS ||--o{ RECORDS : owns
  USERS ||--o{ FEEDBACK_ITEMS : submits
  USERS o|--o{ FEEDBACK_ITEMS : assigned_to
  FEEDBACK_ITEMS ||--o{ FEEDBACK_COMMENTS : discusses
  FEEDBACK_ITEMS ||--o{ FEEDBACK_STATUS_HISTORY : tracks
  USERS o|--o{ AUDIT_EVENTS : acts
  WORKSPACES o|--o{ AUDIT_EVENTS : scopes
```
