-- Feedback screenshots (user content). The file itself lives on the feedback volume under
-- <id>.<ext>; this row is its index. Deleting a message or ticket removes the rows; the application
-- removes the files after the commit.
CREATE TABLE feedback_image (
    id         uuid        PRIMARY KEY,
    message_id uuid        NOT NULL REFERENCES feedback_message (id) ON DELETE CASCADE,
    media_type text        NOT NULL CHECK (media_type IN ('image/png', 'image/jpeg', 'image/webp')),
    bytes      bigint      NOT NULL CHECK (bytes > 0),
    width      integer     NOT NULL CHECK (width > 0),
    height     integer     NOT NULL CHECK (height > 0),
    created_at timestamptz NOT NULL
);
CREATE INDEX feedback_image_message_idx ON feedback_image (message_id);

-- Images uploaded per account and UTC day (the account row only). Deleting images never lowers it.
ALTER TABLE feedback_post_counter ADD COLUMN images integer NOT NULL DEFAULT 0;

-- A monotonic order for messages that share a created_at.
ALTER TABLE feedback_message ADD COLUMN seq bigserial;
