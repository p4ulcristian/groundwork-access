-- A device sign-in ended without signing in (refused, or the device asked for another).
DELETE FROM groundwork_access.device_sign_ins WHERE device_sign_in__handle = param('device-sign-in/handle')
