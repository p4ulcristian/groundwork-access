-- A device gone.
DELETE FROM groundwork_access.devices WHERE device__id = param('device/id')
