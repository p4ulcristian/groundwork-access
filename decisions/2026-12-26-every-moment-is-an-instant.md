# Every moment groundwork-access takes or hands out is an Instant

> From Claudia, 2026-12-26, with groundwork-postgres's [a timestamptz comes back as an Instant](https://github.com/p4ulcristian/groundwork-postgres/blob/main/decisions/2026-12-26-a-timestamptz-comes-back-as-an-instant.md).

**Decision:** a session's, a token's, a grant's and a device sign-in's times are `java.time.Instant`s: as the app gives them (`:ends-at`), as they are written, as they are read and as they are handed back. `OffsetDateTime` is gone from the library.

**Why:** groundwork-postgres read a timestamptz as an `OffsetDateTime`, so this library turned each one by hand, in four files, and not everywhere: `list-tokens` and `list-grants` handed out Instants, `list-sessions` handed out the `OffsetDateTime`s as they came. Now the row's value is the value, and nothing is turned.

**What follows for an app:** `list-sessions`'s `:session/created-at` and `:session/ends-at` are Instants (they were `OffsetDateTime`s). Nothing else it sees changes. It needs the groundwork-postgres that reads a timestamptz as an Instant.
