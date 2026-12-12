-- The grant of a fingerprint, if it hasn't ended, locked until the taking
-- is written: two sessions taking its last place one after the other.
SELECT grant__id, grant__action, grant__table, grant__row_id, grant__takers_left, grant__ends_at
FROM groundwork_access.grants
WHERE grant__fingerprint = param('grant/fingerprint') AND grant__ends_at > now()
FOR UPDATE
