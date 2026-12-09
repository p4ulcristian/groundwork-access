-- The live device sign-in a handle's fingerprint names: whom it was approved as, if anyone yet, and its end.
SELECT device_sign_in__approved_as, device_sign_in__as_device, device_sign_in__ends_at FROM groundwork_access.device_sign_ins
WHERE device_sign_in__handle = param('device-sign-in/handle')
  AND device_sign_in__ends_at > now()
