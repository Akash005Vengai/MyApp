CREATE INDEX records_archived_scope_idx ON records (workspace_id, owner_id, module_id, id)
    WHERE archived_at IS NOT NULL;
