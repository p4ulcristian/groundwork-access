-- One of a person's sessions ended: by its fingerprint, only if it is theirs.
DELETE FROM groundwork_access.sessions
WHERE session__fingerprint = param('session/fingerprint')
  AND session__person_id = param('session/person-id')
RETURNING session__fingerprint
