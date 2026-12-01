-- Shared Trading Post order books (/v2/commerce/listings), one row per requested item, reused for ten minutes.
-- Levels are stored in API order (buys: highest price first, sells: lowest price first) as parallel arrays:
-- the unit price of each level and the CUMULATIVE quantity up to and including it. There is no account column.
-- no_listings marks an item the API answered without any listings (it is absent from the response).
CREATE TABLE tp_order_books (
    item_id         INTEGER     PRIMARY KEY,
    buy_prices      INTEGER[]   NOT NULL DEFAULT '{}',
    buy_cumulative  BIGINT[]    NOT NULL DEFAULT '{}',
    sell_prices     INTEGER[]   NOT NULL DEFAULT '{}',
    sell_cumulative BIGINT[]    NOT NULL DEFAULT '{}',
    no_listings     BOOLEAN     NOT NULL DEFAULT FALSE,
    fetched_at      TIMESTAMPTZ NOT NULL
);
