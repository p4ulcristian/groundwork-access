-- The live device sign-in an approve code's fingerprint names that nobody approved yet: the code its device shows.
SELECT device_sign_in__user_code, device_sign_in__ends_at FROM groundwork_access.device_sign_ins
WHERE device_sign_in__approve_code = param('device-sign-in/approve-code')
  AND device_sign_in__approved_as IS NULL
  AND device_sign_in__ends_at > now()
