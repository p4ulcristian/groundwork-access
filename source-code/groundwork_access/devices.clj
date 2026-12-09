(ns groundwork-access.devices
  "A device is a tablet or a phone that belongs to one scope (a shop's floor
   tablet) and signs in as itself, not as a person. It has an id of its
   own, which its sessions, its membership and the rows it writes name in
   the place of a person's; a row in groundwork_access.devices says it is a
   device, of which scope, named what, made by whom. It is a member of its
   own scope only, holding roles there like a person; its sessions carry
   the flag :device, so a scope kind's :denies refuse devices what no
   device may do. Removed, its sessions, tokens and membership end with it."
  (:require
   [clojure.string :as str]
   [groundwork-access.memberships :as memberships]
   [groundwork-access.sessions :as sessions]
   [groundwork-access.tokens :as tokens]
   [groundwork-postgres.api :as postgres])
  (:import
   (java.util UUID)))

(defn- make-query [file-name]
  (postgres/make-query-from-sql-file (str "groundwork_access/" file-name)))

(def ^:private insert-device         (make-query "insert_device.sql"))
(def ^:private find-device-row       (make-query "find_device.sql"))
(def ^:private find-devices-of-scope (make-query "find_devices_of_scope.sql"))
(def ^:private update-device-name    (make-query "update_device_name.sql"))
(def ^:private delete-device         (make-query "delete_device.sql"))
(def ^:private find-scope            (make-query "find_scope.sql"))

(defn- refuse [message data]
  (throw (ex-info message data)))

(defn- check-name! [device-name]
  (when-not (and (string? device-name) (not (str/blank? device-name)) (<= (count device-name) 200))
    (refuse (str "A device's name is text of 1 to 200 characters, not " (pr-str device-name))
            {:type :groundwork-access/bad-device :name device-name})))

(defn- turn-row-into-device [{:device/keys [id scope-kind scope-id name made-by made-at]}]
  {:device/id id :device/scope [(keyword scope-kind) scope-id] :device/name name
   :device/made-by made-by :device/made-at made-at})

(defn find-device [pool-or-transaction device-id]
  (some-> (postgres/find-one-row pool-or-transaction find-device-row {:device/id device-id}) turn-row-into-device))

(defn list-devices [pool-or-transaction [kind scope-id]]
  (mapv turn-row-into-device
        (postgres/find-rows pool-or-transaction find-devices-of-scope {:device/scope-kind (name kind) :device/scope-id scope-id})))

(defn add-device! [transaction {:keys [scope name made-by role-ids]}]
  (let [[kind scope-id] scope]
    (check-name! name)
    (when-not (and (keyword? kind) (uuid? scope-id)
                   (postgres/find-one-row transaction find-scope {:scope/kind (clojure.core/name kind) :scope/id scope-id}))
      (refuse (str "There is no scope " (pr-str scope) " to add a device to")
              {:type :groundwork-access/bad-device :scope scope}))
    (when-not (or (nil? made-by) (uuid? made-by))
      (refuse (str "A device's :made-by is a person's id, or nil, not " (pr-str made-by))
              {:type :groundwork-access/bad-device :made-by made-by}))
    (let [device-id (UUID/randomUUID)]
      (postgres/run-statement! transaction insert-device {:device/id device-id :device/scope-kind (clojure.core/name kind)
                                                          :device/scope-id scope-id :device/name name :device/made-by made-by})
      (memberships/add-membership! transaction scope device-id role-ids)
      device-id)))

(defn rename-device! [transaction device-id device-name]
  (check-name! device-name)
  (pos? (postgres/run-statement! transaction update-device-name {:device/id device-id :device/name device-name})))

(defn remove-device! [transaction device-id]
  (if-let [{:device/keys [scope]} (find-device transaction device-id)]
    (do (sessions/delete-sessions-of-person! transaction device-id)
        (tokens/delete-tokens-of-person! transaction device-id)
        (memberships/remove-membership! transaction scope device-id)
        (postgres/run-statement! transaction delete-device {:device/id device-id})
        true)
    false))

(defn sign-in-device! [pool request device-id {:keys [settings tables session-lasts] :as options}]
  (when-not (and (map? options) (contains? options :session-lasts))
    (refuse "sign-in-device!'s options are {:settings :tables :session-lasts}, every key written out"
            {:type :groundwork-access/bad-options :options (some-> options (dissoc :settings))}))
  (when-not (find-device pool device-id)
    (refuse (str device-id " is no device's id")
            {:type :groundwork-access/not-a-device :device-id device-id}))
  (sessions/sign-in! pool request device-id {:settings settings :tables tables :session-flags #{:device}
                                             :session-lasts session-lasts :outside-subjects {}}))
