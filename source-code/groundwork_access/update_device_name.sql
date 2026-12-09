-- A device's new name.
UPDATE groundwork_access.devices SET device__name = param('device/name') WHERE device__id = param('device/id')
