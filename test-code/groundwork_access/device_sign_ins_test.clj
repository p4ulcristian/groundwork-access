(ns groundwork-access.device-sign-ins-test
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
   {:shop {:table :shops :actions {:orders/see #{:read}} :roles {"Floor" #{:orders/see}}
           :parent nil :single? false :denies []}}))

(def ^:private paul #uuid "00000000-0000-4000-8000-00000000000a")
(def ^:private shop-7 #uuid "70000000-0000-4000-8000-000000000007")

(defn- cookie-of [set-cookie] (first (str/split set-cookie #";")))

(defn- device-request [& set-cookies]
  {:request-method :get :headers {"cookie" (str/join "; " (map cookie-of set-cookies))}})

(defn- asker-of [step set-cookie]
  ((juxt :groundwork-access/person-id :groundwork-access/session-flags)
   (steps/run-steps-until-answered [step] {:groundwork-steps/request {:request-method :post
                                                                      :headers {"origin" "https://app.test" "cookie" (cookie-of set-cookie)}}
                                           :groundwork-steps/log test-log/log})))

(def ^:private options {:tables [] :session-lasts :session-days})

(deftest a-device-is-signed-in-by-an-approval
  (if-not port
    (println "groundwork-access.device-sign-ins-test: skipped, ACCESS_TEST_PORT is not set")
    (let [pool (test-settings/start-pool! (System/getenv "ACCESS_TEST_USER") 2)
          step (access/make-find-session-step pool settings)]
      (try
        (postgres/run-statement! pool (postgres/make-query-from-sql-text "test" "DROP SCHEMA IF EXISTS groundwork_access CASCADE; DROP SCHEMA IF EXISTS groundwork_postgres CASCADE") {})
        (with-out-str @(:slow-part (postgres/migrate! pool (test-settings/declare-tables (into [access/sessions-table access/grants-table access/session-grants-table access/tokens-table access/outside-subjects-table access/device-sign-ins-table] access/access-tables)) [] test-settings/migrate-options)))
        (testing "as the person who approves it"
          (let [{:keys [user-code approve-code set-cookie seconds-left]} (access/start-device-sign-in! pool {:headers {}} settings)]
            (is (re-matches #"[A-Z]{4}-[A-Z]{4}" user-code))
            (is (= 300 seconds-left))
            (is (str/starts-with? set-cookie "app_session_device="))
            (is (= :waiting (:status (access/take-device-sign-in! pool (device-request set-cookie) settings options))) "nobody approved it yet")
            (is (= user-code (:user-code (access/find-device-sign-in-to-approve pool approve-code))) "the approve page sees the code the device shows")
            (is (nil? (access/find-device-sign-in-to-approve pool (str approve-code "x"))) "another code names nothing")
            (is (= :ended (:status (access/take-device-sign-in! pool (device-request) settings options))) "without the handle's cookie: nothing")
            (is (= user-code (access/approve-device-sign-in! pool approve-code {:person-id paul})))
            (is (nil? (access/approve-device-sign-in! pool approve-code {:person-id paul})) "approved once")
            (let [{:keys [status person-id device? set-cookies]} (access/take-device-sign-in! pool (device-request set-cookie) settings options)]
              (is (= [:signed-in paul false] [status person-id device?]))
              (is (= [paul #{}] (asker-of step (first set-cookies))))
              (is (re-find #"app_session_device=; .*Max-Age=0" (second set-cookies)) "the handle's cookie goes"))
            (is (= :ended (:status (access/take-device-sign-in! pool (device-request set-cookie) settings options))) "taken once")))
        (testing "as a device made for it"
          (let [roles  (postgres/run-in-transaction! pool {:read-only? false :log nil} #(access/add-scope! % scope-kinds :shop shop-7 paul nil))
                device (postgres/run-in-transaction! pool {:read-only? false :log nil}
                         #(access/add-device! % {:scope [:shop shop-7] :name "Booth tablet" :made-by paul :role-ids #{(get roles "Floor")}}))
                {:keys [approve-code set-cookie]} (access/start-device-sign-in! pool {:headers {}} settings)]
            (is (= :groundwork-access/not-a-device
                   (:type (ex-data (try (access/approve-device-sign-in! pool approve-code {:device-id paul}) (catch clojure.lang.ExceptionInfo e e))))))
            (is (string? (access/approve-device-sign-in! pool approve-code {:device-id device})))
            (let [{:keys [status person-id device? set-cookies]} (access/take-device-sign-in! pool (device-request set-cookie) settings options)]
              (is (= [:signed-in device true] [status person-id device?]))
              (is (= [device #{:device}] (asker-of step (first set-cookies)))))))
        (testing "a photo of the QR signs nobody in, and a code ends after its five minutes"
          (let [{:keys [approve-code set-cookie]} (access/start-device-sign-in! pool {:headers {}} settings)]
            (postgres/run-statement! pool (postgres/make-query-from-sql-text "test" "UPDATE groundwork_access.device_sign_ins SET device_sign_in__ends_at = now() - interval '1 second'") {})
            (is (nil? (access/approve-device-sign-in! pool approve-code {:person-id paul})))
            (is (= :ended (:status (access/take-device-sign-in! pool (device-request set-cookie) settings options))))
            (is (= 1 (access/delete-ended-device-sign-ins! pool)))))
        (testing "bad input is refused"
          (is (= :groundwork-access/bad-options
                 (:type (ex-data (try (access/approve-device-sign-in! pool "x" {:person-id paul :device-id paul}) (catch clojure.lang.ExceptionInfo e e))))))
          (is (= :groundwork-access/bad-options
                 (:type (ex-data (try (access/take-device-sign-in! pool {:headers {}} settings {}) (catch clojure.lang.ExceptionInfo e e)))))))
        (finally (postgres/stop-pool! pool))))))
