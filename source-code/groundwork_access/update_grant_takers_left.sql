-- One fewer session may take the grant (one with a number of takers).
UPDATE groundwork_access.grants SET grant__takers_left = grant__takers_left - 1
WHERE grant__id = param('grant/id') AND grant__takers_left > 0
