# A person's sessions are listed, and ended one by one

> Decided by the user, 2026-12-09, from Iron Rainbow's shop devices (#2653): a shop signs tablets in and signs a lost one out from a list.

**Decision:** `list-sessions` answers a person's live sessions, newest first: `[{:session/id :session/flags :session/renews? :session/created-at :session/ends-at}]`. A session's id is its fingerprint, the SHA-256 of its cookie, which the table keeps already and which signs nobody in. `end-session!` ends one of them by that id, only if it is the person's, and answers whether it ended one. The request's own session is the one `find-session-key-of-request` names.

```clojure
(access/list-sessions pool person-id)
(access/end-session! pool person-id session-id)
```

**Why:** `sign-out!` ends the request's own session and `sign-out-everywhere!` all of a person's; neither lets a person (or a shop's manager, for a device) end the session of one browser they no longer hold, a lost tablet, a shared computer. The fingerprint is already the row's key, so no new column and no second id; a fingerprint shown to the person who owns the session is no secret (the cookie is what signs in, and a fingerprint cannot be turned back into it).

**The price:** a session's id changes when its cookie does (a sign-in makes a new one), so a list shown on screen is good until then. Nothing records which browser a session is: an app that wants to name them (\"iPad, Safari\") keeps that itself, by the id.

**Instead of:**
- **a session id of its own, a new column:** a second key for one row, and a migration of every session
- **ending a person's sessions but the request's:** one browser at a time is what a lost tablet needs
