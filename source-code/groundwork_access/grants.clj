(ns groundwork-access.grants
  "Grants: a link that lets its holder do one action on one row
   (decisions/2026-12-12-a-link-that-grants-is-a-grant.md). The giver (a
   person or a visitor) gives only what they hold; the text, 26 characters
   of RFC 4648 base32, is shown once and only its SHA-256 kept, as a
   token's; a session takes it once (take-grant!) and holds it from then
   on, the session lookup reading its live grants in the same statement.
   Who gives, takes, lists and revokes is found from the request
   (groundwork-access.askers); this namespace reads and writes the rows."
  (:require
   [clojure.string :as str]
   [groundwork-postgres.api :as postgres]
   [groundwork-access.asking :as asking]
   [groundwork-access.conditions :as conditions]
   [groundwork-access.cookie :as cookie]
   [groundwork-access.sentences :as sentences]
   [jsonista.core :as json])
  (:import
   (java.security SecureRandom)
   (java.time Duration Instant OffsetDateTime ZoneOffset)
   (java.util UUID)))

(defn- make-query [file-name]
  (postgres/make-query-from-sql-file (str "groundwork_access/" file-name)))

(def ^:private insert-grant             (make-query "insert_grant.sql"))
(def ^:private find-grant-to-take       (make-query "find_grant_to_take.sql"))
(def ^:private insert-session-grant     (make-query "insert_session_grant.sql"))
(def ^:private update-grant-takers-left (make-query "update_grant_takers_left.sql"))
(def ^:private find-session-holds-grant (make-query "find_session_holds_grant.sql"))
(def ^:private find-grants-of-giver     (make-query "find_grants_of_giver.sql"))
(def ^:private delete-grant-of-giver    (make-query "delete_grant_of_giver.sql"))
(def ^:private delete-ended-grants      (make-query "delete_ended_grants.sql"))
(def ^:private move-session-grants      (make-query "move_session_grants.sql"))
(def ^:private move-visitor-grants      (make-query "move_visitor_grants.sql"))
(def ^:private find-asking-setting      (make-query "find_asking_setting.sql"))
(def ^:private set-asking-text          (make-query "set_asking.sql"))

;; -----------------------------------------------------------------------------
;; The text

(def ^:private base32-alphabet "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567")

(def text-length
  "A grant's text: 26 characters of RFC 4648 base32 (A-Z, 2-7), 128 random
   bits and 2 more, so a QR holds the app's address in capitals in
   alphanumeric mode."
  26)

(def ^:private random (SecureRandom.))

(defn make-grant-text
  "26 random characters of RFC 4648 base32."
  []
  (let [chars (char-array text-length)]
    (dotimes [i text-length]
      (aset chars i (.charAt ^String base32-alphabet (.nextInt ^SecureRandom random 32))))
    (String. chars)))

(defn read-grant-text
  "A grant's text as stored: capitals; nil when it can't be one (a QR
   scanned in capitals, a link typed in small letters, both read)."
  [text]
  (when (string? text)
    (let [text (str/upper-case (str/trim text))]
      (when (re-matches #"[A-Z2-7]{26}" text)
        text))))

(defn turn-text-into-fingerprint
  "The SHA-256 of the grant's text in capitals, as hex, as a token's."
  [text]
  (cookie/turn-cookie-value-into-fingerprint text))

;; -----------------------------------------------------------------------------
;; What a grant may be of

(defn- table-key-text [table-key] (sentences/turn-keyword-into-text table-key))

(defn find-grant-problems
  "Why a grant of `action` on `table-key` could never mean anything, or
   nil: the table is one of the app's, has one :uuid primary key, and a
   sentence gives :granted (or [:granted action]) of the action there,
   itself or through a :via of another table's sentence."
  [tables action table-key]
  (let [table (some #(when (= table-key (:table %)) %) tables)]
    (cond
      (nil? table)
      (str table-key " is none of the app's tables")

      (not= [:uuid] (mapv #(sentences/find-column-type table %) (sentences/find-primary-key-columns table)))
      (str table-key " needs a one-column :uuid primary key to be granted on")

      (not (some (fn [{:keys [access table]}]
                   (some (fn [{:keys [to via] :as sentence}]
                           (let [who (if via (:to via) to)
                                 on  (if via (:table via) table)]
                             (and (= on table-key)
                                  (or (and (= :granted who) (contains? (sentences/find-allowed-actions sentence) action))
                                      (= [:granted action] who)))))
                         (when (sequential? access) access)))
                 tables))
      (str "no sentence gives :granted " action " on " table-key ": the grant could never mean anything"))))

(defn- check-grant!
  [tables action [table-key row-id] ^Instant ends-at takers {:keys [grant-longest-days]}]
  (when-let [problem (find-grant-problems tables action table-key)]
    (throw (ex-info (str "A grant of " action " on " table-key ": " problem)
                    {:type :groundwork-access/bad-grant :action action :table table-key})))
  (when-not (uuid? row-id)
    (throw (ex-info "A grant's row is [table-key uuid]" {:type :groundwork-access/bad-grant :row-id row-id})))
  (let [now     (Instant/now)
        longest (.plus now (Duration/ofDays grant-longest-days))]
    (when-not (and (instance? Instant ends-at) (.isAfter ends-at now) (not (.isAfter ends-at longest)))
      (throw (ex-info (str "A grant ends after now and at most " grant-longest-days " days from now (:grant-longest-days)")
                      {:type :groundwork-access/bad-grant-end :ends-at ends-at :longest longest}))))
  (when-not (or (= :any takers) (pos-int? takers))
    (throw (ex-info "A grant's :takers is how many sessions may take it, a positive number, or :any"
                    {:type :groundwork-access/bad-grant :takers takers}))))

;; -----------------------------------------------------------------------------
;; Giving

(defn- does-giver-hold?
  "Whether the giver may do the action on the row by the sentences, as
   the giver acting with every action and holding no grant (a grant is
   never given on by its holder), in the caller's own transaction: who
   that transaction said was asking is told again after."
  [transaction scope-kinds giver action [table-key row-id]]
  (let [before (:asking (postgres/find-one-row transaction find-asking-setting {}))]
    (asking/set-asking-with-every-action! transaction scope-kinds (dissoc giver :grants) false)
    (let [held? (:holds (postgres/find-one-row
                         transaction
                         (postgres/make-query-from-sql-text
                          (str "may " action " on " table-key ", to give it")
                          (str "SELECT CAST(param('grant/row-id') AS uuid) IN (SELECT * FROM "
                               (conditions/find-may-function-name action table-key) "()) AS holds"))
                         {:grant/row-id row-id}))]
      (postgres/find-one-row transaction set-asking-text {:asking before})
      (boolean held?))))

(defn insert-grant!
  "Gives a grant as `giver` ({:person-id :visitor-id …}, the request's
   asker), in the caller's transaction: {:grant-id :text :ends-at}, the text
   shown this once; nil when the giver doesn't hold the action on the row."
  [transaction giver {:keys [settings tables scope-kinds action row ends-at takers]}]
  (check-grant! tables action row ends-at takers settings)
  (when (and (or (:person-id giver) (:visitor-id giver))
             (does-giver-hold? transaction scope-kinds giver action row))
    (let [text     (make-grant-text)
          grant-id (UUID/randomUUID)
          [table-key row-id] row]
      (postgres/run-statement! transaction insert-grant {:grant/id          grant-id
                                                        :grant/fingerprint (turn-text-into-fingerprint text)
                                                        :grant/person-id   (:person-id giver)
                                                        :grant/visitor-id  (when-not (:person-id giver) (:visitor-id giver))
                                                        :grant/action      (sentences/turn-keyword-into-text action)
                                                        :grant/table       (table-key-text table-key)
                                                        :grant/row-id      row-id
                                                        :grant/takers-left (when-not (= :any takers) takers)
                                                        :grant/ends-at     (OffsetDateTime/ofInstant ends-at ZoneOffset/UTC)})
      {:grant-id grant-id :text text :ends-at ends-at})))

;; -----------------------------------------------------------------------------
;; Taking and holding

(defn- turn-grant-row-into-held [{:grant/keys [action table row-id]}]
  [(keyword action) (keyword table) row-id])

(defn take-into-session!
  "The session (its fingerprint) takes the grant of `text`, in the
   caller's transaction: {:grant-id :action :table :row-id :ends-at}, or nil
   for a text that is no live grant, or one whose takers are used up. A
   session holding it already takes it again, and uses no place."
  [transaction session-fingerprint text]
  (when-let [text (read-grant-text text)]
    (when-let [{:grant/keys [id takers-left ends-at] :as grant}
               (postgres/find-one-row transaction find-grant-to-take {:grant/fingerprint (turn-text-into-fingerprint text)})]
      (let [held     (:holds (postgres/find-one-row transaction find-session-holds-grant {:session/fingerprint session-fingerprint :grant/id id}))
            [action table row-id] (turn-grant-row-into-held grant)
            answer   {:grant-id id :action action :table table :row-id row-id :ends-at (.toInstant ^OffsetDateTime ends-at)}]
        (cond
          held                                answer
          (and takers-left (<= takers-left 0)) nil
          :else
          (do (postgres/run-statement! transaction insert-session-grant {:session/fingerprint session-fingerprint :grant/id id})
              (when takers-left
                (postgres/run-statement! transaction update-grant-takers-left {:grant/id id}))
              answer))))))

(defn read-held-grants
  "The session row's grants (find_session.sql's :session/grants, JSON
   [[action table row-id] …]) as #{[action-key table-key row-uuid] …}."
  [grants-json]
  (into #{} (map (fn [[action table row-id]] [(keyword action) (keyword table) (parse-uuid row-id)]))
        (json/read-value (or grants-json "[]"))))

(defn move-at-sign-in!
  "At sign-in, in its transaction: the grants the old session held, the
   new session's; the grants a visitor gave, the person's."
  [transaction old-fingerprint new-fingerprint visitor-id person-id]
  (postgres/run-statement! transaction move-session-grants {:session/fingerprint old-fingerprint :session/new-fingerprint new-fingerprint})
  (when visitor-id
    (postgres/run-statement! transaction move-visitor-grants {:grant/visitor-id visitor-id :grant/person-id person-id})))

;; -----------------------------------------------------------------------------
;; Listing, revoking, forgetting

(defn list-grants-of-giver
  "The giver's grants that haven't ended, newest first: [{:grant-id :action
   :table :row-id :takers-left :held-by :created-at :ends-at}], never their
   text. :takers-left nil: any number."
  [pool {:keys [person-id visitor-id]}]
  (mapv (fn [{:grant/keys [id action table row-id takers-left held-by created-at ends-at]}]
          {:grant-id id :action (keyword action) :table (keyword table) :row-id row-id
           :takers-left takers-left :held-by held-by
           :created-at (.toInstant ^OffsetDateTime created-at) :ends-at (.toInstant ^OffsetDateTime ends-at)})
        (postgres/find-rows pool find-grants-of-giver {:grant/person-id person-id :grant/visitor-id (when-not person-id visitor-id)})))

(defn delete-grant-of-giver!
  "Ends the giver's grant at once; whether it was theirs and there."
  [pool {:keys [person-id visitor-id]} grant-id]
  (pos? (postgres/run-statement! pool delete-grant-of-giver {:grant/id grant-id :grant/person-id person-id
                                                             :grant/visitor-id (when-not person-id visitor-id)})))

(defn delete-ended-grants!
  "Forgets grants that have ended; how many."
  [pool]
  (postgres/run-statement! pool delete-ended-grants {}))
