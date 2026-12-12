-- Forgets grants that have ended (and which sessions held them).
DELETE FROM groundwork_access.grants WHERE grant__ends_at <= now()
