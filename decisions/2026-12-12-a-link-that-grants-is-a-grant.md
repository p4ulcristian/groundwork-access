# A link that grants is a grant

> The user's decision, 2026-12-12, from Iron Rainbow: its phone hand-over QR (a computer's customizer hands guided capture to a phone) held the whole page address and a ~150-character signed token, a 57×57 QR. Looking at why, IR had built "holding this link lets you do X" six ways: two HMAC strings that store nothing (the design hand-over, the rim handoff), three random text columns (an order's `/o/` link, a drop-off code's `/h/`, an invitation), and groundwork-access's own tokens, which act as a whole person. One of the HMAC ones compared a text id with a uuid and refused the rightful owner for three days.

**Decision:** a link that lets its holder do something is a **grant**, a row groundwork-access keeps: *who* gave it, the *action*, the *row* it is on (a table and its id), when it *ends*, how many sessions may still *take* it. Its text is shown once and only its SHA-256 kept, as a token's.

- **Giving.** `make-grant!` takes the request: its asker (a person or a visitor) is the giver, and may give only what they hold: the action on that row, by the same sentences, as the asker acting with every action. A grant of an action no sentence gives `:granted` on that table is refused when it is made: it could never mean anything.
- **Taking.** `take-grant!` takes the request and the text: the request's session holds the grant from then on (a visitor session is started for a request without one). The link is spent into the session; later requests carry nothing but the session's cookie. A session that holds it already takes it again for free; a grant whose takers are used up, ended or revoked is nothing.
- **Holding.** The find-session step reads a session's live grants in the same statement as the session, and the asker carries them, `:grants #{[action table row-id] …}`. Postgres is told them with who is asking (`"granted": {"<action> <table>": ["row id", …]}`).
- **The sentence.** `:to :granted` (and a `:via`'s `:to :granted`): the asker holds a live grant of the sentence's action on this row. A table with such a sentence has one uuid primary key. Like `[:me …]`, it needs no scope: a `:no-scope` handler counts it, and the check counts it held when the asker holds a grant of that action.
- **Revoking and forgetting.** `revoke-grant!` ends one of the asker's own grants at once (every session holding it lets go); `list-grants` lists them; `delete-ended-grants!` is the nightly job's. Sign-in moves a visitor session's grants to the person's new session.
- **What a use means is the app's.** groundwork-access says who may do the action on the row while the grant lives. What the action did (a design handed over, a slot filled) is the app's own row, so "one design per slot" is the app's SQL, not a counter here.

**The text.** 26 characters of RFC 4648 base32 (`A–Z`, `2–7`, 128 random bits), so a QR holds the app's address in capitals in alphanumeric mode: `HTTPS://SHOP.EXAMPLE/G/<26>` is 52 characters, QR version 3, 29×29. Never typed, so it is not a short code: a short code names a row and the page checks who may see it; a grant's text is the permission.

**Why:** the facts of a permission (who, what, which row, until when, who took it) are information. In a signed string they are where nothing can list, revoke or join them, and each app writes its own parser. As rows, every check reads them where every other check is read: the sentence, the check in front of the handler and the gates. The app writes no token check of its own, and a grant can never give more than its giver holds.

**The price:** two tables (`grants`, `session-grants`) and their migration; one more column read by the session lookup; one SQL function (`find_granted_rows`); the asker gains a key.

**Instead of:**
- **a short code as the permission:** 7 random characters of 31 are a name, guessable at scale; a short code's page checks access, a grant's link is the access
- **signed tokens that store nothing:** no list, no revoke, no record of who took it; each app parses its own
- **a token for the giver:** acts as the whole person, everywhere; a grant is one action on one row
- **the text sent on every request:** it would sit in every URL, history and referrer; spent once into the session it is gone from the address
- **a use counter per grant:** what a use is differs by action; the app's row says what happened
