ALTER TABLE module_releases ADD COLUMN superseded BOOLEAN NOT NULL DEFAULT FALSE;

-- Keep obsolete submissions in the audit history without presenting them as current work.
UPDATE module_releases r
SET superseded = TRUE
FROM modules m
WHERE m.id = r.module_id
  AND r.state IN ('IN_REVIEW', 'APPROVED')
  AND (
      r.base_version IS DISTINCT FROM m.active_version
      OR EXISTS (
          SELECT 1 FROM module_releases applied
          WHERE applied.module_id = r.module_id
            AND applied.state = 'PUBLISHED'
            AND applied.applied_at >= r.submitted_at
      )
  );

WITH duplicate_candidates AS (
    SELECT id, row_number() OVER (
        PARTITION BY module_id, kind, base_version, target_version, target_revision
        ORDER BY (state = 'APPROVED') DESC, solo_approval, submitted_at, id
    ) AS submission_order
    FROM module_releases
    WHERE NOT superseded AND state IN ('IN_REVIEW', 'APPROVED')
)
UPDATE module_releases r
SET superseded = TRUE
FROM duplicate_candidates d
WHERE d.id = r.id AND d.submission_order > 1;

CREATE UNIQUE INDEX module_releases_current_submission_idx ON module_releases
    (module_id, kind, base_version, target_version, target_revision) NULLS NOT DISTINCT
    WHERE NOT superseded AND state IN ('IN_REVIEW', 'APPROVED');
