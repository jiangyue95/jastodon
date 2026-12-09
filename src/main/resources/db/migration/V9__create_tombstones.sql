CREATE TABLE tombstones (
    uri TEXT NOT NULL,
    remote_account_id BIGINT NOT NULL REFERENCES remote_accounts (id),
    created_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (uri, remote_account_id)
);
