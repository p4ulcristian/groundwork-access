-- A device sign-in started: its handle's and its approve code's fingerprints (never the values), the code the device shows, its end.
INSERT INTO groundwork_access.device_sign_ins (device_sign_in__handle, device_sign_in__approve_code, device_sign_in__user_code, device_sign_in__ends_at)
VALUES (param('device-sign-in/handle'), param('device-sign-in/approve-code'), param('device-sign-in/user-code'), param('device-sign-in/ends-at'))
