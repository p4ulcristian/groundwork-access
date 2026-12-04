# A read whose answer is the same for everyone may be kept and shown to anyone; groundwork-access names them

> Decided by the user, 2026-12-04, for Groundwork's offline copy (Iron Rainbow's customizer on a bad connection: its catalog answers kept on the device).

**Decision:** `list-reads-the-same-for-everyone` names the handlers whose answer is the same whoever asks, sorted. A handler is one when it acts `:scope :no-scope`, its action only reads (its kind says `#{:read}`), a sentence gives that action `:to :anyone`, and no sentence gives it to `:signed-in` or `[:me …]`. Options, every key required: `{:tables :scope-kinds}`.

```clojure
(access/list-reads-the-same-for-everyone handlers {:tables tables :scope-kinds scope-kinds})
;=> #{:catalog/list-products :shops/find-nearest}
```

**Why:** an offline copy keeps answers on a device and gives them back to whoever opens the page there next: a shop's tablet serves many visitors. A kept answer may hold only what anyone would get. groundwork-access already knows that from the sentences: `:no-scope` counts only the open ways (`check/find-counted-ways`), so `[:member …]` adds nothing there, and `:signed-in` and `[:me …]` are the only ways an asker's own rows come in. An app listing such reads by hand repeats its access rules and drifts from them.

**The price:** what a handler's own steps read past the gates (as the system, or from the request) is the handler's to keep the same; groundwork-access sees only the sentences.

**Instead of:**
- **every `:no-scope` read:** a `[:me …]` or `:signed-in` sentence puts the asker's rows in the answer
- **a flag on the handler (`:keepable? true`):** a second statement of what the sentences already say, which can say the opposite
- **the app's own list:** the same, out of sight of the access rules
