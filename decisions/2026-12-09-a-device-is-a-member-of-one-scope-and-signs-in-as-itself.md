# A device is a member of one scope, and signs in as itself

> Decided by the user, 2026-12-09, from Iron Rainbow's shop devices (#2653): a shop's floor tablets sign in as the shop's, not as the manager who set them up.

**Decision:** a device is a row in `groundwork_access.devices` (in `access-tables`): an id of its own, the one scope it belongs to, a name, who added it and when. `add-device!` makes one in the caller's transaction with a membership of its scope holding the roles it is given, and returns its id. The id stands where a person's would: its sessions, its membership, the rows it writes. `add-membership!` refuses a device in any other scope (`:groundwork-access/device-elsewhere`). `sign-in-device!` makes its session as `sign-in!` does a person's, always with the flag `:device` and no outside subject, so a scope kind's `:denies` refuse devices what no device may do. `remove-device!` ends its sessions and tokens and removes its membership and row; the rows it wrote keep its id. `rename-device!`, `find-device` (nil for a person's id) and `list-devices` complete it. A removed scope takes its devices' rows with it.

```clojure
(access/add-device! transaction {:scope [:shop shop-id] :name "Booth tablet" :made-by manager-id :role-ids #{floor-role}})
(access/sign-in-device! pool request device-id {:settings settings :tables tables :session-lasts :session-days})
```

**Why:** a tablet on a shop floor is the shop's, not a person's. Signed in as the person who set it up, it carried their rights (an owner's: the team, the money) and every action on it was theirs in the history. A device with its own id, its own roles in one scope and a flag on its sessions is what the check, the gates, the denies and the history already understand: none of them changes. The app's own tables that name who did something can name the device's id; the app keeps whatever else it wants to say about it.

**The price:** a device holds roles like a member, so an app that lists a scope's members by its memberships lists its devices too, unless it leaves out `list-devices`' ids. groundwork-access keeps no people table, so an app whose tables reference its own people table needs a row there for the device (Iron Rainbow's `users`, with a kind).

**Instead of:**
- **the device as the person who approved it:** their rights on the floor, and their name on everything the tablet does
- **a device as a new kind of asker beside persons:** every sentence, the gates' functions and "what may I do?" would learn a second kind of id, for what a membership already says
- **a flag on the session alone, no row:** nothing to list, rename or remove; the flag would be all that says it is a device
