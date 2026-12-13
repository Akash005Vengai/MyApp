CREATE TABLE feedback_items (
    id UUID PRIMARY KEY,
    creator_id UUID NOT NULL REFERENCES users (id),
    title VARCHAR(200) NOT NULL CHECK (length(btrim(title)) > 0),
    description VARCHAR(4000) NOT NULL CHECK (length(btrim(description)) > 0),
    status VARCHAR(24) NOT NULL DEFAULT 'SUBMITTED'
        CHECK (status IN ('SUBMITTED', 'UNDER_REVIEW', 'ACCEPTED', 'REJECTED')),
    revision BIGINT NOT NULL DEFAULT 0 CHECK (revision >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX feedback_items_creator_idx ON feedback_items (creator_id, id);

INSERT INTO permissions (id, code) VALUES ('34154fd7-5d8b-40d5-81ea-c7859f2a824b', 'feedback.review');

INSERT INTO role_permissions (role_id, permission_id)
SELECT id, '34154fd7-5d8b-40d5-81ea-c7859f2a824b' FROM roles WHERE code = 'SUPER_ADMIN';
