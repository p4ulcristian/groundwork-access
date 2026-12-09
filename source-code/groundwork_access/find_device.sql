-- A device, if there is one by this id.
SELECT device__id, device__scope_kind, device__scope_id, device__name, device__made_by, device__made_at
FROM groundwork_access.devices
WHERE device__id = param('device/id')
