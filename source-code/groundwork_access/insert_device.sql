-- A device of a scope: a tablet or a phone that signs in as the scope's, not as a person.
INSERT INTO groundwork_access.devices (device__id, device__scope_kind, device__scope_id, device__name, device__made_by)
VALUES (param('device/id'), param('device/scope-kind'), param('device/scope-id'), param('device/name'), param('device/made-by'))
