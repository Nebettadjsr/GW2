CREATE TABLE account_shared_inventory (
    account_id  UUID        NOT NULL REFERENCES account_registry (account_id) ON DELETE CASCADE,
    slot        INTEGER     NOT NULL,
    item_id     INTEGER,
    count       INTEGER,
    binding     TEXT,
    bound_to    TEXT,
    charges     INTEGER,
    stats_id    INTEGER,
    stats_attrs JSONB,
    fetched_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT account_shared_inventory_pkey PRIMARY KEY (account_id, slot)
);

COMMENT ON TABLE account_shared_inventory IS
    'Shared inventory slots from /v2/account/inventory, published with the bank in the BANK generation.';
