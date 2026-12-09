-- The approved device sign-in a handle's fingerprint names, deleted as it is read: one request signs its device in.
DELETE FROM groundwork_access.device_sign_ins
WHERE device_sign_in__handle = param('device-sign-in/handle')
  AND device_sign_in__approved_as IS NOT NULL
  AND device_sign_in__ends_at > now()
RETURNING device_sign_in__approved_as, device_sign_in__as_device
