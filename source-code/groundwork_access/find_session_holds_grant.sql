-- Whether a session holds a grant already.
SELECT EXISTS (SELECT 1 FROM groundwork_access.session_grants
               WHERE session_grant__session_fingerprint = param('session/fingerprint')
                 AND session_grant__grant_id = param('grant/id')) AS holds
