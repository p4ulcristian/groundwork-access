# A row may be had by the email the login proved

> The user's decision, 2026-12-17, from Iron Rainbow (#2840): a quote a shop sends to a customer's email should become the customer's once she signs in with that email, and show in her requests. IR already did this twice, by hand: a guest's order and her questions to shops become hers at sign-in when her email is theirs, each an UPDATE in the login's system actor, where no sentence could see the rule. The third, a quote, was tried from the quote page and the gates refused it: changing who owns a quote changes who reads its facts and files, so it needs more than the right to update. The rule was right; nothing could say it.

**Decision:** a new who word, **`[:my-email column]`**: the person signed in whose **login proved** the email the column holds.

- **Proved, not typed.** `sign-in!` takes `:verified-email`: the email the identity provider says it verified. The session keeps it, trimmed and lower-case (`session__verified_email`). An app passes it only when its login proved it (WorkOS's `email_verified`); leave it out, or nil, otherwise. An email a person merely typed is no proof, so no sentence counts it.
- **Read like the person.** The session lookup reads it with the session; the asker carries it as `:email`; Postgres is told it with who is asking (`"email"`), and `groundwork_access.find_asking_email()` returns it. `[:my-email col]` is `lower(btrim(col)) = (SELECT groundwork_access.find_asking_email())`: null for nobody proving one, so it never holds for a visitor, a token (a token proves no email) or a login that proved none.
- **A sentence like `[:me …]`.** It needs no scope: `:no-scope` handlers count it, and "what may I do?" counts it for anyone signed in. The column must be a `:string`. In a `:via`, its column joins the guard as a `[:me …]`'s does.
- **Claiming is two sentences, not a function.** An app that lets a person take a row by its email says both halves: touched while nobody's and sent to her proven email (`:to [:my-email :quote/email] :when [:none :quote/owner-id]`), and as it ends up, hers (`:to [:me :quote/owner-id]`). The gates hold both on the same UPDATE: she can claim only a row sent to her, only for herself, never one someone owns.

**Why:** the rule "a row sent to your email is yours" is a fact about who may have what, the gates' business. As hand-written SQL inside a system actor it is invisible to the sentences, the check, explain-refusal and the leak test, and each app writes it again per table. As a who word it is one line per table, proved by the same machinery as every other sentence.

**The price:** one optional column on the sessions table and its migration; one SQL function; the asker and the context gain a key; sign-in gains an optional option.

**Instead of:**
- **the app's system actor writes it:** works, but the rule lives where no sentence sees it, and an actor that may re-own rows may re-own any of them
- **compare with the person's row (`users.email`):** groundwork-access doesn't know the app's people table, and an email stored there may never have been verified
- **a grant per quote:** a grant is a link someone holds; here nobody holds anything but their own proven email
- **every email the person ever proved:** one per session is what the login proved now; a person who changes email signs in again
