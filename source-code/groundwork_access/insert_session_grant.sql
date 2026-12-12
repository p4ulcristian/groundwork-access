-- A session takes a grant; nothing when it holds it already.
INSERT INTO groundwork_access.session_grants (session_grant__session_fingerprint, session_grant__grant_id)
VALUES (param('session/fingerprint'), param('grant/id'))
ON CONFLICT DO NOTHING
RETURNING session_grant__grant_id
