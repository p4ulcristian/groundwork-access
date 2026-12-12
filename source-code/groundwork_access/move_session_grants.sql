-- At sign-in: the grants the old session held, the new session's.
UPDATE groundwork_access.session_grants SET session_grant__session_fingerprint = param('session/new-fingerprint')
WHERE session_grant__session_fingerprint = param('session/fingerprint')
