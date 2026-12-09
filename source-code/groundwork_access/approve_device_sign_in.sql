-- A device sign-in approved, as whom it signs the device in as (a person or a device): once, while it is live.
UPDATE groundwork_access.device_sign_ins
SET device_sign_in__approved_as = param('device-sign-in/approved-as'),
    device_sign_in__as_device   = param('device-sign-in/as-device')
WHERE device_sign_in__approve_code = param('device-sign-in/approve-code')
  AND device_sign_in__approved_as IS NULL
  AND device_sign_in__ends_at > now()
RETURNING device_sign_in__user_code
