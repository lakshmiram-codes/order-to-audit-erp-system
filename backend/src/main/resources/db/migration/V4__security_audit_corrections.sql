-- Phase 3 Security Audit Corrections:
-- Per-user token_version allows immediate invalidation of previously issued JWTs
-- upon user password changes, admin password resets, or role updates.
ALTER TABLE users
    ADD COLUMN IF NOT EXISTS token_version BIGINT NOT NULL DEFAULT 0;
