-- groundwork_access.find_asking_email: The email the asking person's login proved theirs (sign-in!'s :verified-email), trimmed and lower-case, from groundwork_access.asking (set_asking.sql); null for none, a visitor and a token.
-- Declared to groundwork-postgres by groundwork_access.api/function-files.
CREATE OR REPLACE FUNCTION groundwork_access.find_asking_email() RETURNS text
LANGUAGE sql STABLE AS $$
  SELECT NULLIF(NULLIF(current_setting('groundwork_access.asking', true), '')::jsonb ->> 'email', '')
$$
