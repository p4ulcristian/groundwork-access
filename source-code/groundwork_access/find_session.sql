-- The session of a fingerprint, if it hasn't ended; whether it is pushed
-- out when seen again; the grants it holds that haven't ended, as JSON
-- [[action, table, row id] …], in the same statement.
SELECT s.session__person_id, s.session__visitor_id, s.session__flags, s.session__verified_email, s.session__renews, s.session__ends_at,
       coalesce((SELECT jsonb_agg(jsonb_build_array(g.grant__action, g.grant__table, g.grant__row_id))
                 FROM groundwork_access.session_grants sg
                 JOIN groundwork_access.grants g ON g.grant__id = sg.session_grant__grant_id
                 WHERE sg.session_grant__session_fingerprint = s.session__fingerprint AND g.grant__ends_at > now()),
                '[]'::jsonb)::text AS session__grants
FROM groundwork_access.sessions s
WHERE s.session__fingerprint = param('session/fingerprint') AND s.session__ends_at > now()
