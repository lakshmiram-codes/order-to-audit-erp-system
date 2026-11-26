-- Phase 3 Final Account-Lock Security Correction:
-- Distinguish administrative/security account locking from account activation status.
ALTER TABLE users
    ADD COLUMN IF NOT EXISTS account_locked BOOLEAN NOT NULL DEFAULT FALSE;
