-- Feedback tickets (user content, not disposable GW2 cache). account_id has no foreign key on
-- purpose: it is null once the account's data is deleted, and tickets need no registry row.
CREATE TABLE feedback_ticket (
    id              uuid        PRIMARY KEY,
    number          bigint      GENERATED ALWAYS AS IDENTITY UNIQUE,
    account_id      uuid,
    kind            text        NOT NULL CHECK (kind IN ('BUG', 'WRONG_ITEM_DATA', 'IDEA', 'OTHER')),
    title           text        NOT NULL CHECK (char_length(title) <= 80),
    reply_in_game   boolean     NOT NULL,
    account_name    text        CHECK (account_name IS NULL OR (reply_in_game AND char_length(account_name) <= 100)),
    client_info     text        CHECK (char_length(client_info) <= 300),
    status          text        NOT NULL CHECK (status IN ('OPEN', 'CLOSED', 'DELETED')),
    deleted_by      text        CHECK (deleted_by IN ('USER', 'OPERATOR', 'ACCOUNT_DATA')),
    created_at      timestamptz NOT NULL,
    last_message_at timestamptz NOT NULL,
    user_read_at    timestamptz,
    operator_read_at timestamptz,
    deleted_at      timestamptz
);
CREATE INDEX feedback_ticket_account_idx ON feedback_ticket (account_id, last_message_at DESC);
CREATE INDEX feedback_ticket_last_message_idx ON feedback_ticket (last_message_at);

CREATE TABLE feedback_message (
    id           uuid        PRIMARY KEY,
    ticket_id    uuid        NOT NULL REFERENCES feedback_ticket (id) ON DELETE CASCADE,
    author       text        NOT NULL CHECK (author IN ('USER', 'OPERATOR', 'SYSTEM')),
    text         text        NOT NULL CHECK (char_length(text) <= 4000),
    system_event text,
    created_at   timestamptz NOT NULL
);
CREATE INDEX feedback_message_ticket_idx ON feedback_message (ticket_id, created_at);

-- One row per account and UTC day, plus one 'GLOBAL' row per day. Deleting a ticket never lowers them.
CREATE TABLE feedback_post_counter (
    scope_key    text        NOT NULL,
    utc_day      date        NOT NULL,
    posts        integer     NOT NULL DEFAULT 0,
    last_post_at timestamptz,
    PRIMARY KEY (scope_key, utc_day)
);
