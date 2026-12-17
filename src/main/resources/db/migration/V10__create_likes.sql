CREATE TABLE likes (
    note_id UUID NOT NULL REFERENCES notes (id),
    actor_id TEXT NOT NULL,
    liked_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (note_id, actor_id)
);
