(ns groundwork-access.devices-test
  "The Postgres tests run when ACCESS_TEST_PORT is set; they say
   they were skipped otherwise."
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [groundwork-access.api :as access]
   [groundwork-access.test-log :as test-log]
   [groundwork-access.test-settings :as test-settings]
   [groundwork-postgres.api :as postgres]
   [groundwork-steps.api :as steps]))

(def ^:private port (some-> (System/getenv "ACCESS_TEST_PORT") parse-long))

(def ^:private settings {:cookie-name "app_session" :session-days 30 :visitor-session-days 2 :renew-after-minutes 60 :allowed-origin "https://app.test" :secure-cookie? true
                         :token-lead "app_" :token-shown-characters 10 :token-longest-days 30 :grant-longest-days 30 :outside-issuers []})

(def ^:private scope-kinds
  (access/check-scope-kinds
   {:shop {:table   :shops
           :actions {:orders/see #{:read} :orders/edit #{:read :insert :update} :team/manage #{:read :update}}
           :roles   {"Floor" #{:orders/see :orders/edit}}
           :parent nil :single? false :denies [{:deny #{:team/manage} :session :device}]}}))

(def ^:private paul #uuid "00000000-0000-4000-8000-00000000000a")
(def ^:private shop-7 #uuid "70000000-0000-4000-8000-000000000007")
(def ^:private shop-8 #uuid "80000000-0000-4000-8000-000000000008")

(defn- run-find-session [step set-cookie]
  (steps/run-steps-until-answered [step] {:groundwork-steps/request {:request-method :post
                                                                     :headers {"origin" "https://app.test"
                                                                               "cookie" (first (str/split set-cookie #";"))}}
                                          :groundwork-steps/log test-log/log}))

(deftest a-device-signs-in-as-itself
  (if-not port
    (println "groundwork-access.devices-test: skipped, ACCESS_TEST_PORT is not set")
    (let [pool (test-settings/start-pool! (System/getenv "ACCESS_TEST_USER") 2)
          step (access/make-find-session-step pool settings)]
      (try
        (postgres/run-statement! pool (postgres/make-query-from-sql-text "test" "DROP SCHEMA IF EXISTS groundwork_access CASCADE; DROP SCHEMA IF EXISTS groundwork_postgres CASCADE") {})
        (with-out-str @(:slow-part (postgres/migrate! pool (test-settings/declare-tables (into [access/sessions-table access/grants-table access/session-grants-table access/tokens-table access/outside-subjects-table] access/access-tables)) [] test-settings/migrate-options)))
        (let [roles  (postgres/run-in-transaction! pool {:read-only? false :log nil}
                       (fn [transaction]
                         (access/add-scope! transaction scope-kinds :shop shop-8 paul nil)
                         (access/add-scope! transaction scope-kinds :shop shop-7 paul nil)))
              device (postgres/run-in-transaction! pool {:read-only? false :log nil}
                       #(access/add-device! % {:scope [:shop shop-7] :name "Booth tablet" :made-by paul :role-ids #{(get roles "Floor")}}))]
          (testing "added: an id of its own, a row, and a membership holding its roles"
            (is (uuid? device))
            (is (= {:device/id device :device/scope [:shop shop-7] :device/name "Booth tablet" :device/made-by paul}
                   (dissoc (access/find-device pool device) :device/made-at)))
            (is (= [device] (mapv :device/id (access/list-devices pool [:shop shop-7]))))
            (is (= [] (access/list-devices pool [:shop shop-8])))
            (is (= {[:shop shop-7] #{:orders/see :orders/edit}} (access/list-actions-of-person pool scope-kinds device))))
          (testing "a person's id is no device's"
            (is (nil? (access/find-device pool paul))))
          (testing "a member of its own scope only"
            (is (= :groundwork-access/device-elsewhere
                   (:type (ex-data (try (access/add-membership! pool [:shop shop-8] device #{})
                                        (catch clojure.lang.ExceptionInfo e e)))))))
          (testing "a bad name or a scope that isn't there is refused"
            (is (= :groundwork-access/bad-device
                   (:type (ex-data (try (postgres/run-in-transaction! pool {:read-only? false :log nil}
                                          #(access/add-device! % {:scope [:shop shop-7] :name " " :made-by paul :role-ids #{}}))
                                        (catch clojure.lang.ExceptionInfo e e))))))
            (is (= :groundwork-access/bad-device
                   (:type (ex-data (try (postgres/run-in-transaction! pool {:read-only? false :log nil}
                                          #(access/add-device! % {:scope [:shop (random-uuid)] :name "Tablet" :made-by paul :role-ids #{}}))
                                        (catch clojure.lang.ExceptionInfo e e)))))))
          (testing "renamed"
            (is (true? (postgres/run-in-transaction! pool {:read-only? false :log nil} #(access/rename-device! % device "Booth tablet 1"))))
            (is (= "Booth tablet 1" (:device/name (access/find-device pool device)))))
          (testing "signed in: the session is the device's, flagged :device"
            (is (= :groundwork-access/not-a-device
                   (:type (ex-data (try (access/sign-in-device! pool {:headers {}} paul {:settings settings :tables [] :session-lasts :session-days})
                                        (catch clojure.lang.ExceptionInfo e e))))))
            (let [{:keys [set-cookie]} (access/sign-in-device! pool {:headers {}} device {:settings settings :tables [] :session-lasts :session-days})
                  context (run-find-session step set-cookie)]
              (is (= [device #{:device}] ((juxt :groundwork-access/person-id :groundwork-access/session-flags) context)))
              (is (= [#{:device}] (mapv :session/flags (access/list-sessions pool device))))
              (testing "removed: its sessions, membership and row end"
                (is (true? (postgres/run-in-transaction! pool {:read-only? false :log nil} #(access/remove-device! % device))))
                (is (nil? (:groundwork-access/person-id (run-find-session step set-cookie))) "signed out at once")
                (is (nil? (access/find-device pool device)))
                (is (= {} (access/list-actions-of-person pool scope-kinds device)))
                (is (false? (postgres/run-in-transaction! pool {:read-only? false :log nil} #(access/remove-device! % device))) "once"))))
          (testing "a removed scope takes its devices with it"
            (let [other (postgres/run-in-transaction! pool {:read-only? false :log nil}
                          #(access/add-device! % {:scope [:shop shop-8] :name "Front desk" :made-by paul :role-ids #{}}))]
              (postgres/run-in-transaction! pool {:read-only? false :log nil} #(access/remove-scope! % [:shop shop-8]))
              (is (nil? (access/find-device pool other)))))
          (testing "the tables migrate again unchanged (a deploy migrates an existing database)"
            (is (string? (with-out-str @(:slow-part (postgres/migrate! pool (test-settings/declare-tables (into [access/sessions-table access/grants-table access/session-grants-table access/tokens-table access/outside-subjects-table] access/access-tables)) [] test-settings/migrate-options)))))))
        (finally (postgres/stop-pool! pool))))))
