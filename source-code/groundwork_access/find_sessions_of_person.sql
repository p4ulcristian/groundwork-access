-- A person's live sessions, newest first: each by its fingerprint (a hash of the cookie, which signs nobody in), its flags and its times.
SELECT session__fingerprint, session__flags, session__renews, session__created_at, session__ends_at
FROM groundwork_access.sessions
WHERE session__person_id = param('session/person-id')
  AND session__ends_at > now()
ORDER BY session__created_at DESC
