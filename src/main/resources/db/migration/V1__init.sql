CREATE TABLE accounts (
    id            BIGSERIAL PRIMARY KEY,
    username      VARCHAR(32)  NOT NULL,
    username_key  VARCHAR(128) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    role          VARCHAR(16)  NOT NULL CHECK (role IN ('USER', 'ADMIN', 'SUPERADMIN')),
    status        VARCHAR(16)  NOT NULL CHECK (status IN ('ACTIVE', 'FROZEN')),
    token_version BIGINT       NOT NULL DEFAULT 0,
    score         BIGINT       NOT NULL DEFAULT 0,
    last_login    TIMESTAMPTZ,
    last_active   TIMESTAMPTZ,
    last_press    TIMESTAMPTZ,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_accounts_username_key UNIQUE (username_key)
);

CREATE INDEX idx_accounts_status_role ON accounts (status, role);
CREATE INDEX idx_accounts_leaderboard ON accounts (score DESC, username_key ASC) WHERE status = 'ACTIVE';

CREATE TABLE registration_requests (
    id            BIGSERIAL PRIMARY KEY,
    username      VARCHAR(32)  NOT NULL,
    username_key  VARCHAR(128) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    status        VARCHAR(16)  NOT NULL CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    decided_at    TIMESTAMPTZ,
    decided_by    BIGINT REFERENCES accounts (id),
    CONSTRAINT uq_registration_username_key UNIQUE (username_key)
);

CREATE INDEX idx_registration_status ON registration_requests (status, id);

CREATE TABLE button_state (
    id      SMALLINT PRIMARY KEY CHECK (id = 1),
    perfect BOOLEAN NOT NULL DEFAULT FALSE
);

INSERT INTO button_state (id, perfect) VALUES (1, FALSE);
