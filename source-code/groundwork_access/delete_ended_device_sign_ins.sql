-- The device sign-ins nobody finished, forgotten.
DELETE FROM groundwork_access.device_sign_ins WHERE device_sign_in__ends_at <= now()
