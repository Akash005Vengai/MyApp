# Architecture diagrams

## System context

```mermaid
flowchart LR
  U[Invited user] --> L[LifeOS]
  A[Configuration or support administrator] --> L
  O[VPS operator] --> L
  L --> B[Encrypted off-host backup]
  L -. approved later .-> S[SMTP or approved integration]
```

## Containers

```mermaid
flowchart LR
  W[React Web and PWA] --> E[HTTPS reverse proxy]
  M[Expo mobile later] --> E
  E --> A[Spring Boot REST and jobs]
  A --> D[(PostgreSQL)]
  A --> F[(Private files)]
```

## Components and access boundaries

```mermaid
flowchart LR
  API[REST controllers] --> I[Identity and session]
  API --> Z[Authorization and workspace policy]
  API --> C[Configuration and release]
  API --> R[Records and validation]
  API --> F[Feedback and reports]
  C --> M[Published manifest and UI definitions]
  M --> R
  R --> Z
  F --> Z
  R --> O[Outbox]
  O --> J[Jobs, rules, workflows and notifications]
  J --> Z
  C --> L[Audit]
  R --> L
  J --> L
```

Configuration admins can operate the configuration plane. Private records, files, reports and workflow actions require independent workspace and resource authorization. The VPS operator can access infrastructure and encrypted recovery material under operational policy.

## Deployment

```mermaid
flowchart LR
  Internet --> N[Nginx HTTPS]
  subgraph VPS
    N --> S[Versioned frontend assets]
    N -->|loopback| A[Compose API]
    A -->|private bridge| P[(PostgreSQL volume)]
    A --> V[(Attachment volume)]
    P --> B[Backup job]
    V --> B
  end
  B --> R[(Encrypted off-host storage)]
```

## Authentication

```mermaid
sequenceDiagram
  participant U as Browser
  participant A as Identity API
  participant D as PostgreSQL
  U->>A: Fetch CSRF token
  U->>A: Submit credentials and CSRF token
  A->>D: Check throttle, account and password hash
  A->>D: Create fresh session and audit
  A-->>U: Set secure session cookie
  U->>A: Request authorized workspace
  A->>D: Resolve live account and membership
  A-->>U: Return permitted workspace
```

## Dynamic module rendering

```mermaid
sequenceDiagram
  participant U as User portal
  participant A as API
  participant C as Published catalog
  U->>A: Request workspace modules and configuration
  A->>A: Authorize workspace, module and fields
  A->>C: Resolve pinned definitions
  A-->>U: Return permitted declarative configuration
  U->>U: Render form and table from registry
  U->>A: Request permitted record page
```

## Configuration publishing

```mermaid
sequenceDiagram
  participant U as Admin Studio
  participant A as Release service
  participant D as PostgreSQL
  U->>A: Save draft with version and preview
  U->>A: Submit manifest for validation and review
  A->>D: Store immutable candidate and approvals
  U->>A: Publish approved candidate
  A->>D: Lock catalog and revalidate candidate
  A->>D: Atomically update active release and audit
  A-->>U: Return published release ID
```

## Dynamic record creation

```mermaid
sequenceDiagram
  participant U as User portal
  participant A as Record service
  participant D as PostgreSQL
  U->>A: Submit workspace, module and field values
  A->>D: Resolve release and acquire shared publication lock
  A->>A: Enforce scope and validate field values
  alt Valid and authorized
    A->>D: Commit record, audit and configured events
    A-->>U: Return record version
  else Rejected
    A-->>U: Return Problem Details
  end
```

## Workflow execution

```mermaid
sequenceDiagram
  participant R as Record service
  participant D as PostgreSQL
  participant W as Job worker
  R->>D: Commit change and outbox event
  W->>D: Claim bounded job lease
  W->>W: Check current permissions and workflow limits
  W->>D: Commit effect and execution step with deduplication key
  alt Retryable failure
    W->>D: Persist retry schedule
  else Completion
    W->>D: Mark job complete
  end
```

## Feedback lifecycle

```mermaid
flowchart LR
  S[Submitted] --> R[Under review]
  R --> N[Needs information] --> R
  R --> A[Accepted] --> P[Planned] --> I[In progress] --> T[Testing]
  T --> L[Ready for release] --> E[Released] --> C[Closed]
  R --> X[Rejected or duplicate]
  R --> D[Deferred] --> R
  C --> O[Reopened] --> R
```
