CREATE TABLE configuration_catalog (
    id SMALLINT PRIMARY KEY CHECK (id = 1),
    row_version BIGINT NOT NULL DEFAULT 0 CHECK (row_version >= 0)
);

INSERT INTO configuration_catalog (id) VALUES (1);
