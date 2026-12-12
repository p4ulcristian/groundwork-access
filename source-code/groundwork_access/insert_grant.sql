-- A grant someone gave: its fingerprint, never its text; the giver; the
-- action, table and row; how many sessions may still take it; its end.
INSERT INTO groundwork_access.grants (grant__id, grant__fingerprint, grant__person_id, grant__visitor_id, grant__action,
                                      grant__table, grant__row_id, grant__takers_left, grant__ends_at)
VALUES (param('grant/id'), param('grant/fingerprint'), param('grant/person-id'), param('grant/visitor-id'), param('grant/action'),
        param('grant/table'), param('grant/row-id'), param('grant/takers-left'), param('grant/ends-at'))
