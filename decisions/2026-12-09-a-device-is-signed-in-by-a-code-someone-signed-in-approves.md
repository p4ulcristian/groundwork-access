# A device is signed in by a code someone signed in approves

> Decided by the user, 2026-12-09, from Iron Rainbow's shop devices (#2653): a shop signs eight to ten tablets in, and a Home Screen app forgot its Safari's session.

**Decision:** `start-device-sign-in!` starts a sign-in for a device with nobody signed in: a row in `groundwork_access.device_sign_ins` (`device-sign-ins-table`), five minutes, with two secrets kept only as fingerprints. The **handle** goes into a cookie of the device's own (the settings' cookie name with `_device`); it is what later gets the session. The **approve code** goes, in the app's approve address, into a QR the device shows beside a short **user code** (`BCDF-GHJK`, no vowels, no letters read as digits). Someone signed in on another device opens the address; the app shows the user code (`find-device-sign-in-to-approve`) and approves (`approve-device-sign-in!`) as its asker (`{:person-id}`) or as a device it made for a scope (`{:device-id}`), once. The device asks (`take-device-sign-in!`): waiting, ended, or signed in, its session made (`sign-in!` with no flags, or `sign-in-device!`) and the row taken in the statement that reads it, so one request signs it in. `delete-ended-device-sign-ins!` forgets the unfinished, for a nightly job. The pages are the app's.

**Why:** typing an email and fetching a code from a mailbox on every tablet is what made a shop's first days a chore; a device whose cookie is lost (a Home Screen app) has the same problem. The direction keeps it safe: the new device shows the code and someone signed in approves it, so a photo of the QR approves nothing without a session, and the handle that gets the session never leaves the device. An outside issuer's device flow (WorkOS's) is approved only on the issuer's page, in a browser the phone's camera opens and nobody is signed in to.

**The price:** a device approved as a person is that person, with their rights, until the app signs it out; approving as a device (`add-device!`) is what keeps a floor tablet to its scope. A device asking every few seconds is a request every few seconds while it waits, for at most five minutes.

**Instead of:**
- **a signed-in device shows a QR that signs the new one in:** a picture that grants a session
- **the codes kept as they are:** a table of live sign-in secrets; the fingerprints are enough to find them
- **the outside issuer's device flow:** approved only on its page, and its sign-in is always a person
