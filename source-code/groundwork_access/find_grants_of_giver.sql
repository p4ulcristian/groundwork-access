-- The grants a person (or a visitor) gave that haven't ended, newest
-- first, with how many sessions hold each; never their text.
SELECT g.grant__id, g.grant__action, g.grant__table, g.grant__row_id, g.grant__takers_left, g.grant__created_at, g.grant__ends_at,
       (SELECT count(*) FROM groundwork_access.session_grants sg WHERE sg.session_grant__grant_id = g.grant__id) AS grant__held_by
FROM groundwork_access.grants g
WHERE (g.grant__person_id = param('grant/person-id') OR g.grant__visitor_id = param('grant/visitor-id'))
  AND g.grant__ends_at > now()
ORDER BY g.grant__created_at DESC
