-- A scope's devices, by name.
SELECT device__id, device__scope_kind, device__scope_id, device__name, device__made_by, device__made_at
FROM groundwork_access.devices
WHERE device__scope_kind = param('device/scope-kind') AND device__scope_id = param('device/scope-id')
ORDER BY device__name, device__id
