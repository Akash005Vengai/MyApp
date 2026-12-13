ALTER TABLE records ADD UNIQUE (id, module_id, workspace_id, owner_id);

CREATE TABLE record_relationships (
    source_id UUID NOT NULL,
    source_module_id UUID NOT NULL,
    target_id UUID NOT NULL,
    target_module_id UUID NOT NULL,
    workspace_id UUID NOT NULL,
    owner_id UUID NOT NULL,
    relationship_key VARCHAR(60) NOT NULL CHECK (relationship_key ~ '^[a-z][a-z0-9_]{0,59}$'),
    source_single BOOLEAN NOT NULL,
    target_single BOOLEAN NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (source_id, relationship_key, target_id),
    FOREIGN KEY (source_id, source_module_id, workspace_id, owner_id)
        REFERENCES records (id, module_id, workspace_id, owner_id),
    FOREIGN KEY (target_id, target_module_id, workspace_id, owner_id)
        REFERENCES records (id, module_id, workspace_id, owner_id),
    CHECK (source_id <> target_id)
);

CREATE UNIQUE INDEX record_relationships_source_single_idx ON record_relationships (source_id, relationship_key)
    WHERE source_single;
CREATE UNIQUE INDEX record_relationships_target_single_idx ON record_relationships (source_module_id, relationship_key, target_id)
    WHERE target_single;
CREATE INDEX record_relationships_target_idx ON record_relationships (target_id);
CREATE INDEX record_relationships_module_idx ON record_relationships (source_module_id);
