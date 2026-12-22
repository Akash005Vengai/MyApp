CREATE TABLE finance_accounts (
    workspace_id UUID NOT NULL REFERENCES workspaces (id),
    id UUID NOT NULL,
    name VARCHAR(120) NOT NULL CHECK (length(btrim(name)) > 0),
    currency VARCHAR(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    minor_units SMALLINT NOT NULL CHECK (minor_units BETWEEN 0 AND 4),
    PRIMARY KEY (workspace_id, id),
    UNIQUE (workspace_id, id, currency, minor_units)
);

CREATE TABLE finance_transactions (
    workspace_id UUID NOT NULL REFERENCES workspaces (id),
    id UUID NOT NULL,
    kind VARCHAR(8) NOT NULL,
    from_account_id UUID,
    to_account_id UUID,
    currency VARCHAR(3) NOT NULL,
    minor_units SMALLINT NOT NULL,
    amount NUMERIC NOT NULL CHECK (amount > 0 AND amount < 1000000000000000 AND scale(amount) <= minor_units),
    note VARCHAR(200) CHECK (length(btrim(note)) > 0),
    posted_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (workspace_id, id),
    FOREIGN KEY (workspace_id, from_account_id, currency, minor_units)
        REFERENCES finance_accounts (workspace_id, id, currency, minor_units),
    FOREIGN KEY (workspace_id, to_account_id, currency, minor_units)
        REFERENCES finance_accounts (workspace_id, id, currency, minor_units),
    CHECK (
        (kind = 'INCOME' AND from_account_id IS NULL AND to_account_id IS NOT NULL)
        OR (kind = 'EXPENSE' AND from_account_id IS NOT NULL AND to_account_id IS NULL)
        OR (kind = 'TRANSFER' AND from_account_id IS NOT NULL AND to_account_id IS NOT NULL AND from_account_id <> to_account_id)
    )
);

CREATE INDEX finance_transactions_recent_idx ON finance_transactions (workspace_id, posted_at DESC, id DESC);
CREATE INDEX finance_transactions_from_idx ON finance_transactions (workspace_id, from_account_id) WHERE from_account_id IS NOT NULL;
CREATE INDEX finance_transactions_to_idx ON finance_transactions (workspace_id, to_account_id) WHERE to_account_id IS NOT NULL;

-- A null account identifies the external side of an income or expense transaction.
-- Deriving both postings from one immutable row keeps them balanced in one currency.
CREATE VIEW finance_postings AS
SELECT workspace_id, id AS transaction_id, from_account_id AS account_id, currency, -amount AS amount
FROM finance_transactions
UNION ALL
SELECT workspace_id, id, to_account_id, currency, amount
FROM finance_transactions;
