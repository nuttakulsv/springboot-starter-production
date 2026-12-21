-- Bumped when a password changes. Access tokens carry it as the "ver" claim and stop working once it moves on.
ALTER TABLE users ADD COLUMN token_version integer NOT NULL DEFAULT 0;
