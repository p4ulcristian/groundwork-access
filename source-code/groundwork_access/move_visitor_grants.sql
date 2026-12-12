-- At sign-in: the grants a visitor gave, the person's, so they list and revoke them.
UPDATE groundwork_access.grants SET grant__person_id = param('grant/person-id'), grant__visitor_id = NULL
WHERE grant__visitor_id = param('grant/visitor-id')
