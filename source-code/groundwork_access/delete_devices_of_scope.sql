-- A removed scope's devices go with it.
DELETE FROM groundwork_access.devices WHERE device__scope_kind = param('device/scope-kind') AND device__scope_id = param('device/scope-id')
