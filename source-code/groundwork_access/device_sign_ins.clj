(ns groundwork-access.device-sign-ins
  "Signing a device in by a code someone signed in approves. A device with
   nobody signed in (a shop's floor tablet, a phone's Home Screen app)
   starts one and shows its QR (the approve code, in the app's approve
   address) and a short user code; a person signed in on another device
   opens the address, sees the user code and approves, as themselves or as
   a device of a scope (groundwork-access.devices); the device, asking every
   few seconds, takes it and is signed in.

   Two secrets, kept only as fingerprints: the handle, in the device's own
   cookie, which is what gets the session; and the approve code, which the
   QR carries and which only names the sign-in to someone signed in, who
   approves it as themselves. A photo of the QR signs nobody in. Five
   minutes; approved once; taken once."
  (:require
   [groundwork-access.cookie :as cookie]
   [groundwork-access.devices :as devices]
   [groundwork-access.sessions :as sessions]
   [groundwork-access.settings :as settings]
   [groundwork-postgres.api :as postgres])
  (:import
   (java.security SecureRandom)
   (java.time Duration Instant OffsetDateTime ZoneOffset)))

(defn- make-query [file-name]
  (postgres/make-query-from-sql-file (str "groundwork_access/" file-name)))

(def ^:private insert-sign-in       (make-query "insert_device_sign_in.sql"))
(def ^:private find-to-approve-query (make-query "find_device_sign_in_to_approve.sql"))
(def ^:private approve-sign-in      (make-query "approve_device_sign_in.sql"))
(def ^:private find-sign-in         (make-query "find_device_sign_in.sql"))
(def ^:private take-sign-in         (make-query "take_device_sign_in.sql"))
(def ^:private delete-sign-in       (make-query "delete_device_sign_in.sql"))
(def ^:private delete-ended-sign-ins (make-query "delete_ended_device_sign_ins.sql"))

(def lifetime-seconds
  "How long a device sign-in lasts, from the code on the screen to the device's request after the approval."
  300)

(def ^:private user-code-letters
  "The user code's letters: capitals without vowels (no words) and without letters read as digits."
  "BCDFGHJKLMNPQRSTVWXZ")

(defonce ^:private random (SecureRandom.))

(defn- make-user-code []
  (let [letter #(nth user-code-letters (.nextInt ^SecureRandom random (count user-code-letters)))
        four   #(apply str (repeatedly 4 letter))]
    (str (four) "-" (four))))

(defn- handle-cookie-name [{:keys [cookie-name]}] (str cookie-name "_device"))

(defn- seconds-left [^OffsetDateTime ends-at]
  (max 0 (.toSeconds (Duration/between (OffsetDateTime/now ZoneOffset/UTC) ends-at))))

(defn start! [pool request settings]
  (let [{:keys [secure-cookie?] :as settings} (settings/check-settings settings)
        handle       (cookie/make-cookie-value)
        approve-code (cookie/make-cookie-value)
        user-code    (make-user-code)]
    (postgres/run-in-transaction! pool {:read-only? false :log nil}   ; groundwork-access's own: keeps no work
                                  (fn [transaction]
                                    ;; the device's earlier sign-in, if any, ends: one at a time per device
                                    (when-let [old (cookie/find-cookie-value request (handle-cookie-name settings))]
                                      (postgres/run-statement! transaction delete-sign-in {:device-sign-in/handle (cookie/turn-cookie-value-into-fingerprint old)}))
                                    (postgres/run-statement! transaction insert-sign-in
                                                             {:device-sign-in/handle       (cookie/turn-cookie-value-into-fingerprint handle)
                                                              :device-sign-in/approve-code (cookie/turn-cookie-value-into-fingerprint approve-code)
                                                              :device-sign-in/user-code    user-code
                                                              :device-sign-in/ends-at      (OffsetDateTime/ofInstant (.plusSeconds (Instant/now) lifetime-seconds) ZoneOffset/UTC)})))
    {:user-code    user-code
     :approve-code approve-code
     :seconds-left lifetime-seconds
     :set-cookie   (cookie/make-set-cookie-text (handle-cookie-name settings) handle lifetime-seconds secure-cookie?)}))

(defn find-to-approve [pool approve-code]
  (when (string? approve-code)
    (when-let [{:device-sign-in/keys [user-code ends-at]} (postgres/find-one-row pool find-to-approve-query {:device-sign-in/approve-code (cookie/turn-cookie-value-into-fingerprint approve-code)})]
      {:user-code user-code :seconds-left (seconds-left ends-at)})))

(defn approve! [pool-or-transaction approve-code {:keys [person-id device-id] :as as}]
  (when-not (or (and (uuid? person-id) (nil? device-id)) (and (uuid? device-id) (nil? person-id)))
    (throw (ex-info (str "A device sign-in is approved as {:person-id id} or {:device-id id}, not " (pr-str as))
                    {:type :groundwork-access/bad-options :as as})))
  (when (and device-id (not (devices/find-device pool-or-transaction device-id)))
    (throw (ex-info (str device-id " is no device's id") {:type :groundwork-access/not-a-device :device-id device-id})))
  (when (string? approve-code)
    (some-> (postgres/find-one-row pool-or-transaction approve-sign-in
                                   {:device-sign-in/approve-code (cookie/turn-cookie-value-into-fingerprint approve-code)
                                    :device-sign-in/approved-as  (or person-id device-id)
                                    :device-sign-in/as-device    (some? device-id)})
            :device-sign-in/user-code)))

(defn- ended [settings]
  {:status :ended :set-cookies [(cookie/make-set-cookie-text (handle-cookie-name settings) "" 0 (:secure-cookie? settings))]})

(defn take! [pool request settings {:keys [tables session-lasts] :as options}]
  (when-not (and (map? options) (contains? options :tables) (contains? options :session-lasts))
    (throw (ex-info "take-device-sign-in!'s options are {:tables :session-lasts}, every key written out"
                    {:type :groundwork-access/bad-options :options options})))
  (let [settings (settings/check-settings settings)
        handle   (some-> (cookie/find-cookie-value request (handle-cookie-name settings)) cookie/turn-cookie-value-into-fingerprint)
        live     (when handle (postgres/find-one-row pool find-sign-in {:device-sign-in/handle handle}))]
    (cond
      (nil? live)
      (ended settings)

      (nil? (:device-sign-in/approved-as live))
      {:status :waiting :seconds-left (seconds-left (:device-sign-in/ends-at live))}

      :else
      (if-let [{:device-sign-in/keys [approved-as as-device]} (postgres/find-one-row pool take-sign-in {:device-sign-in/handle handle})]
        (let [{:keys [set-cookie]} (if as-device
                                     (devices/sign-in-device! pool request approved-as {:settings settings :tables tables :session-lasts session-lasts})
                                     (sessions/sign-in! pool request approved-as {:settings settings :tables tables :session-flags #{}
                                                                                  :session-lasts session-lasts :outside-subjects {}}))]
          {:status      :signed-in
           :person-id   approved-as
           :device?     (boolean as-device)
           :set-cookies [set-cookie (first (:set-cookies (ended settings)))]})
        (ended settings)))))

(defn delete-ended! [pool]
  (postgres/run-statement! pool delete-ended-sign-ins {}))
