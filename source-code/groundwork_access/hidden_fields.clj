(ns groundwork-access.hidden-fields
  "Hidden fields: an answer's fields the asker sees only while holding an
   action, the app's map, written once, as data:

     {:customer/name :customers/read :customer/phone :customers/read :order/total :pricing/read}

   After a handler's steps answer, each named field whose action the asker
   doesn't hold is taken out of the answer, in maps at any depth (in
   vectors, lists, sets and other maps): its key is gone, not nil. A
   refusal is left as it is.

   Held where: in every scope the handler acts in, as Postgres is told
   them for its steps (acting/make-telling's :holding): the scopes the
   gates give the steps rows through.
   - :scope [kind param]: the scope the param names.
   - :record: the scopes the record's columns name, and those its action
     reaches it through sideways (a [:member <kind of one scope>], a :via),
     each where the asker holds what its sentences need.
   - :every-scope-holding-the-action: every scope holding it; the answer
     mixes rows of them all and groundwork-access can't tell which row is
     whose, so a field stays only when its action is held in all of them.
   - :no-scope, and any handler told no scope (its rows come only from
     open sentences: anyone, anyone signed in, the asker's own [:me …]
     rows): nothing is hidden. Those rows are everyone's or the asker's own.
   An action counts as held as list-actions-of-person counts it (the
   person's roles there, or above it for the actions of its kind and the
   kinds below), and not while a session flag denies it. The check works
   all of it out with what it already knows; no statement more."
  (:require
   [groundwork-access.scope-kinds :as scope-kinds]
   [groundwork-steps.api :as steps]
   [malli.core :as malli]))

(defn find-problems
  "The problems of the app's :hidden-fields map, each named action one a
   scope kind has (the shape, namespaced keywords to namespaced keywords,
   is the options' check)."
  [hidden-fields scope-kinds]
  (for [[field action] (sort-by (comp str key) hidden-fields)
        :when (nil? (scope-kinds/find-kind-of-action scope-kinds action))]
    (str ":hidden-fields names " field " to " action ", which no scope kind has")))

(defn- find-required-fields
  "The hidden fields an answer shape requires: a :map's entry of one, not
   {:optional true}, anywhere malli walks it (not through a :ref). A shape
   malli can't read with its default registry: none, the runner's to read."
  [answer-shape hidden-fields]
  (let [found (volatile! (sorted-set-by #(compare (str %1) (str %2))))]
    (try
      (malli/walk answer-shape
                  (fn [schema _path _children _options]
                    (when (= :map (malli/type schema))
                      (doseq [[k properties] (malli/children schema)
                              :when (and (contains? hidden-fields k) (not (:optional properties)))]
                        (vswap! found conj k)))
                    schema))
      (catch clojure.lang.ExceptionInfo _ nil))
    @found))

(defn find-problems-of-answer-shape
  "A handler's :answer-shape requiring a hidden field: an asker without its
   action would get an answer that doesn't fit, and the runner's
   :groundwork-steps/failed."
  [handler-name answer-shape hidden-fields]
  (when (and answer-shape (seq hidden-fields))
    (for [field (find-required-fields answer-shape hidden-fields)]
      (str handler-name ": its :answer-shape requires " field ", a hidden field: make it {:optional true}, "
           "since an asker without " (get hidden-fields field) " gets the answer without it"))))

(defn find-fields-by-action
  "{action #{field …}}: the map turned around, once, when the handlers are made."
  [hidden-fields]
  (reduce-kv (fn [by-action field action] (update by-action action (fnil conj #{}) field)) {} hidden-fields))

(defn- is-denied-by-flag?
  "Whether a session flag of the asker's denies the action (as the check's
   find-flag-deny asks it)."
  [scope-kinds action session-flags]
  (and (seq session-flags)
       (boolean (some #(and (:session %) (contains? session-flags (:session %))
                            (scope-kinds/does-deny-apply? % action nil))
                      (scope-kinds/find-denies scope-kinds)))))

(defn find-hidden
  "The fields hidden from this asker: #{} when the handler is told no
   scope, or they hold every action the map names; else the fields of each
   action not held in every scope Postgres is told, or denied by a session
   flag."
  [fields-by-action scope-kinds scopes actions-by-scope session-flags]
  (if (empty? scopes)
    #{}
    (reduce-kv (fn [hidden action fields]
                 (if (and (every? #(contains? (get actions-by-scope % #{}) action) scopes)
                          (not (is-denied-by-flag? scope-kinds action session-flags)))
                   hidden
                   (into hidden fields)))
               #{} fields-by-action)))

(defn remove-hidden
  "The value without the hidden fields, in one pass: each map's key of one
   taken out, in maps, vectors, lists and sets at any depth. A part with
   nothing to take out is the same object, not a copy."
  [value hidden]
  (cond
    (map? value)
    (reduce-kv (fn [m k v]
                 (if (contains? hidden k)
                   (dissoc m k)
                   (let [v' (remove-hidden v hidden)]
                     (if (identical? v v') m (assoc m k v')))))
               value value)

    (vector? value)
    (reduce-kv (fn [out i v]
                 (let [v' (remove-hidden v hidden)]
                   (if (identical? v v') out (assoc out i v'))))
               value value)

    (set? value)
    (into (empty value) (map #(remove-hidden % hidden)) value)

    (sequential? value)
    (doall (map #(remove-hidden % hidden) value))

    :else
    value))

(defn hide-in-answer
  "The context with the hidden fields taken out of its answer: those the
   check put at :groundwork-access/hidden-fields, or, when nothing put them
   there (a step took them out, or the check didn't run), every field the
   map names. A refusal, or no answer, as it is."
  [context fields-by-action]
  (let [answer (:groundwork-steps/answer context ::none)]
    (if (or (= ::none answer) (empty? fields-by-action) (steps/is-error-answer? answer))
      context
      (let [hidden (get context :groundwork-access/hidden-fields
                        (into #{} (mapcat val) fields-by-action))]
        (if (empty? hidden)
          context
          (assoc context :groundwork-steps/answer (remove-hidden answer hidden)))))))
