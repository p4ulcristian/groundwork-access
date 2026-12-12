-- Ends a grant at once, only the giver's own: every session holding it lets go.
DELETE FROM groundwork_access.grants
WHERE grant__id = param('grant/id')
  AND (grant__person_id = param('grant/person-id') OR grant__visitor_id = param('grant/visitor-id'))
