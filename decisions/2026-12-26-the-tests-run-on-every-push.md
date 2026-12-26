# The tests run on every push

> From 2026-12-26: groundwork-background-jobs v0.6.7 was released with seven of its tests erroring against the groundwork-postgres it pinned. Nothing ran a Groundwork library's tests but whoever remembered to.

**Decision:** GitHub runs `clojure -X:test` on every push and every pull request (`.github/workflows/tests.yaml`), with a Postgres 18 of the run's own, so the Postgres tests run too. A run in which a test skipped itself fails: the tests skip without a database, which is right on a laptop and would be a green lie here.

**Why:** a library is released by tagging a commit, and every app that takes the tag trusts it. A red mark on that commit is seen before the tag is; a test nobody ran is not.

**Instead of:** a release script that runs the tests first (it guards only the releases made with it); the apps' own tests (they find a broken library late, and say it about the app).

Not changed: how the tests run by hand (README).
