# An answer leaves without the fields the asker may not see; the app names them once, each to an action

> Decided by the user, 2026-12-09, from Iron Rainbow's shop devices (#2653).

**Decision:** `put-access-into-handlers` takes `:hidden-fields`, required like every option (`{}` for none): the answer fields an asker sees only while holding an action, named once, as data, each action one a scope kind has.

```clojure
(access/put-access-into-handlers handlers {:pool app-pool :tables tables :scope-kinds scope-kinds
                                            :find-session-step find-session
                                            :hidden-fields {:customer/name :customers/read :customer/phone :customers/read
                                                            :order/total :pricing/read}})
```

Once a handler's steps have answered, each named field whose action the asker doesn't hold is taken out of the answer, in maps at any depth (in vectors, lists, sets and maps): the key is gone, never nil. A key not named stays; a refusal stays as it is. The action is held as `list-actions-of-person` counts it (the person's roles in the scope, or above it for the actions of its kind and the kinds below), and not while a session flag denies it, in every scope the handler's steps are told (the scopes the gates give them rows through):

- `:scope [kind param]`: the scope the param names.
- `:record`: the record's scopes (its columns'), and those its action reaches it through sideways (a `[:member <kind of one scope>]`, a `:via`), each where the asker holds what the action's sentences need there.
- `:every-scope-holding-the-action`: every scope holding it. The answer mixes rows of all of them and groundwork-access can't tell which row is whose, so a field stays only when its action is held in all of them.
- `:no-scope`, and any handler told no scope (its rows come only from open sentences: anyone, anyone signed in, the asker's own `[:me …]` rows): nothing is hidden.

The check works out which fields are hidden with what it already knows (the asker's actions by scope, read for the check; the scopes it tells Postgres), so no statement is added, and puts them at `:groundwork-access/hidden-fields` in the context, which the steps may read (a step may skip reading a hidden column). The answer is then walked once, and not at all when nothing is hidden: an asker holding every named action pays nothing. A context without that key (a step took it out, or the check didn't run) hides every named field. A named system actor runs no handler (`run-as-system!` is the app's own function), so its answers are never touched. The start refuses, with every other problem at once, a named action no scope kind has and an `:answer-shape` that requires a named field (an asker without the action would get an answer that doesn't fit it, and the runner's `:groundwork-steps/failed`): it must say `{:optional true}`.

**Why:** a member of a shop may see an order without seeing the customer's personal details or its prices. Iron Rainbow's shop devices are shared, and the roles there decide who sees what, by data, not by endpoint. Every endpoint saying it by its own code would be forgotten on the next one, and a hidden value sent to the browser and not shown has still left the server. The scopes the steps are told are exactly those the gates give rows through, so the field's action is asked where the rows came from: a member is asked in their shop; a customer reading their own order is told no scope and sees it whole, as do the answers that are the same for everyone (`list-reads-the-same-for-everyone`'s).

**The price:** a field is named once for the whole app: the same key means the same thing in every answer. An `:every-scope-holding-the-action` answer hides a field everywhere when its action is missing in one of the scopes (prices held in shop A, not in B: no prices in either). A handler told no scope hides nothing, so what its steps read past the gates (as the system, or from an ungated table) is theirs to keep from the asker. Only keyword keys of maps are matched; a value under another key, a string key or a value inside a text is not. `run-as-asker-of-request!` and the app's own routes are not handlers and are not walked.

**Instead of:**
- **per-handler code, or a key on each handler:** the next handler forgets it; the map is one statement for every answer
- **taking fields out of the SQL (column grants, a view per role):** Postgres's column rules don't know scopes, and a hidden column would break every query that names it
- **the browser hiding them:** the values still leave the server
- **nil in place of the value:** a key with nil says there is one; an absent key fits an optional shape and says nothing
- **held in any one of the scopes (`:every-scope-holding-the-action`):** shows shop B's prices to someone who holds pricing only in shop A
- **hiding every named field where no scope is told:** a customer would never see their own order's total
