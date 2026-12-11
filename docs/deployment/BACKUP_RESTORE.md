# Backup and recovery design

Use a daily PostgreSQL custom-format logical dump, attachment objects, deployment manifest and operator configuration. Restic to an approved encrypted off-host repository is the proposed default. Keep secrets in a separate protected recovery path. Start with seven daily, four weekly and three monthly snapshots and review capacity. Proposed initial targets are 24-hour RPO and four-hour RTO.

Pause write endpoints and drain active jobs briefly to get a coordinated snapshot, or prove that immutable attachment snapshots cover every object referenced by the database dump. Encrypt and verify the snapshot before retention pruning. Report age, checksum verification and exit status without logging secrets. Keep recovery credentials independently accessible to the operator.

Restore into a separate Compose project, private volume and temporary directory. Verify manifest, migration compatibility and attachments, then test login, isolation, record reads and integrity. Keep test instances offline from outbound notifications. Record recovery time and actual data age. Confirm keys and procedure periodically. Production restore requires explicit approval and a current recovery point.
