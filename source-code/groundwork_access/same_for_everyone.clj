(ns groundwork-access.same-for-everyone
  "The reads whose answer is the same whoever asks: a copy of one may be
   kept and shown to anyone (groundwork's offline copy keeps them on the
   device, so a shared tablet never shows one visitor another's rows).

   A handler's read is one when:
   - it acts :scope :no-scope (no scope of anyone's: only open sentences count),
   - its action only reads (its kind says #{:read}),
   - a sentence gives its action :to :anyone,
   - and none gives it to :signed-in, to [:me …] (a person or a visitor),
     or to a grant's holder (:granted): those would add the asker's own rows.

   [:member …] and [:system …] sentences don't count for a :no-scope handler
   (groundwork-access.check/find-counted-ways), so they change nothing here.
   What a handler's own steps read past the gates is theirs to keep the same."
  (:require
   [groundwork-access.scope-kinds :as scope-kinds]
   [groundwork-access.sentences :as sentences]))

(def ^:private ways-of-an-asker
  "The ways of having an action that depend on who asks, for a :no-scope handler."
  #{:signed-in :visitor})

(defn is-same-for-everyone?
  "Whether a handler's answer is the same whoever asks, given every
   action's ways (sentences/find-ways-of-actions)."
  [{:keys [action scope]} scope-kinds ways-of-actions]
  (let [ways (get ways-of-actions action #{})]
    (boolean (and (= :no-scope scope)
                  (scope-kinds/does-action-only-read? scope-kinds action)
                  (contains? ways :anyone)
                  (not-any? ways-of-an-asker ways)
                  (not-any? #(and (vector? %) (= :granted (first %))) ways)))))

(defn list-reads-the-same-for-everyone
  "The keys of the handlers whose answer is the same whoever asks, sorted."
  [handlers {:keys [tables scope-kinds]}]
  (let [ways-of-actions (sentences/find-ways-of-actions tables)]
    (into (sorted-set)
          (keep (fn [[k handler]] (when (is-same-for-everyone? handler scope-kinds ways-of-actions) k)))
          handlers)))
