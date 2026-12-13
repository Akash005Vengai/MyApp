CREATE TABLE module_release_batches (
    id UUID PRIMARY KEY,
    applied_by UUID NOT NULL REFERENCES users (id),
    applied_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

ALTER TABLE module_releases ADD COLUMN batch_id UUID REFERENCES module_release_batches (id);
ALTER TABLE module_releases ADD CHECK (batch_id IS NULL OR state = 'PUBLISHED');

CREATE UNIQUE INDEX module_releases_batch_module_idx ON module_releases (batch_id, module_id)
    WHERE batch_id IS NOT NULL;
