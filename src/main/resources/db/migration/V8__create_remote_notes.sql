CREATE TABLE remote_notes (
    id UUID PRIMARY KEY,
    remote_account_id BIGINT NOT NULL REFERENCES remote_accounts (id),
    uri TEXT NOT NULL UNIQUE,
    url TEXT,
    summary TEXT,
    untrusted_html TEXT NOT NULL,
    published TIMESTAMPTZ NOT NULL,
    received_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX remote_notes_published_id_idx ON remote_notes (published DESC, id DESC);
CREATE INDEX remote_notes_remote_account_id_idx ON remote_notes (remote_account_id);
