(ns groundwork-access.my-email-test
  "[:my-email column]: a row is had by the person signed in whose login
   proved the email the column holds (sign-in!'s :verified-email), compared
   trimmed and lower-case; never by a visitor, a token, or a person whose
   login proved no email (decisions/2026-12-17-a-row-may-be-had-by-the-email-the-login-proved.md).
   A shop sent quotes by email: Anna's (two, one already Paul's), Cara's.
   Anna claims hers: the gates let her take only a quote with her proven
   email and no owner yet, and only for herself. The sentences' SQL and
   their check run without Postgres; the gates run against Postgres when
   ACCESS_TEST_PORT is set."
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [groundwork-access.test-answers :refer [answer-message refusal without-request-id]]
   [groundwork-postgres.api :as postgres]
   [groundwork-access.api :as access]
   [groundwork-access.sentences :as sentences]
   [groundwork-access.test-log :refer [log]]
   [groundwork-access.test-settings :as test-settings]
   [groundwork-access.test-shaper :refer [shaper]]
   [groundwork-steps.api :as steps]))

(def ^:private port test-settings/port)

(def ^:private scope-kinds
  (access/check-scope-kinds
   {:shop {:table :shops :parent nil :single? false
           :denies  []
           ;; a person's own quotes: no role holds these, sentences give them
           :actions {:quotes/mine #{:read} :quotes/claim #{:read :update}}
           :roles   {}}}))

(def ^:private shops
  {:table :shops :columns [[:shop/id :uuid {:primary-key? true}]]
   :indexes [] :uniques [] :checks [] :references [] :triggers [] :on-change nil :access :public})

(def ^:private quotes
  {:table :quotes
   :columns [[:quote/id :uuid {:primary-key? true}]
             [:quote/email :string]
             [:quote/owner-id :uuid {:optional? true}]]   ; nil: nobody's yet
   :indexes [] :uniques [] :checks [] :references [] :triggers [] :on-change nil
   :access [;; her quotes: the ones she owns, and the ones sent to the email her login proved
            {:allow :quotes/mine :only #{:read} :to [:me :quote/owner-id]}
            {:allow :quotes/mine :only #{:read} :to [:my-email :quote/email]}
            ;; claiming: touched while nobody's and sent to her proven email,
            ;; and as it ends up, hers
            {:allow :quotes/claim :only #{:read :update} :to [:my-email :quote/email] :when [:none :quote/owner-id]}
            {:allow :quotes/claim :only #{:update} :to [:me :quote/owner-id]}]})

(def ^:private tables [shops quotes])

(defn- id [n] (parse-uuid (format "00000000-0000-4000-8000-%012d" n)))

(def ^:private paul (id 1))
(def ^:private anna (id 2))
(def ^:private quote-anna (id 11))
(def ^:private quote-anna-pauls (id 12))   ; sent to Anna's email, already Paul's
(def ^:private quote-cara (id 13))

;; -----------------------------------------------------------------------------
;; Without Postgres

(deftest my-email-compares-the-proven-email-trimmed-and-lower-case
  (is (= "lower(btrim(quote__email)) = (SELECT groundwork_access.find_asking_email())"
         (sentences/turn-who-into-sql [:my-email :quote/email] :quotes/mine quotes {})))
  (is (= :signed-in (sentences/find-way-of-who [:my-email :quote/email] :quotes/mine quotes))
      "had only by someone signed in, as [:me …]"))

(deftest my-email-names-a-string-column
  (let [problems #(try (access/make-sql-conditions % scope-kinds) nil
                       (catch clojure.lang.ExceptionInfo e (str/join "\n" (:problems (ex-data e)))))]
    (is (nil? (problems tables)))
    (is (re-find #"is no column of"
                 (problems [shops (assoc-in quotes [:access 1 :to] [:my-email :quote/mail])])))
    (is (re-find #"must be a :string column"
                 (problems [shops (assoc-in quotes [:access 1 :to] [:my-email :quote/owner-id])])))))

;; -----------------------------------------------------------------------------
;; Against Postgres

(def ^:private settings {:cookie-name "app_session" :session-days 1 :visitor-session-days 1 :renew-after-minutes 60
                         :allowed-origin "http://app.test" :secure-cookie? false
                         :token-lead "app_" :token-shown-characters 10 :token-longest-days 30 :grant-longest-days 30 :outside-issuers []})

(defn- query [text] (postgres/make-query-from-sql-text "a test statement" text))

(defn- answer-with [f] {:name :answer :enter #(steps/add-answer-to-context % (f (:groundwork-access/transaction %) (:groundwork-steps/message-data %)))})

(def ^:private handlers
  {:quotes/mine  {:action :quotes/mine :scope :no-scope
                  :params-shape [:map] :answer-shape [:vector :uuid]
                  :refusals {} :rate-limit nil :run-steps-in nil
                  :steps [(answer-with (fn [t _] (mapv :quote/id (postgres/find-rows t (query "SELECT quote__id FROM quotes ORDER BY quote__id") {}))))]}
   ;; claims every quote it may, as an app's claim step does: the gates pick which
   :quotes/claim {:action :quotes/claim :scope :no-scope
                  :params-shape [:map [:owner :uuid]] :answer-shape [:map [:count :int]]
                  :refusals {} :rate-limit nil :run-steps-in nil
                  :steps [(answer-with (fn [t data] {:count (postgres/run-statement! t (query "UPDATE quotes SET quote__owner_id = param('owner')::uuid") data)}))]}})

(defn- run-sql! [pool text] (postgres/run-statement! pool (query text) {}))

(defn- make-database! [owner-pool]
  (run-sql! owner-pool "DROP SCHEMA IF EXISTS public CASCADE; CREATE SCHEMA public; DROP SCHEMA IF EXISTS groundwork_access CASCADE; DROP SCHEMA IF EXISTS groundwork_postgres CASCADE")
  (run-sql! owner-pool "DO $$ BEGIN IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'groundwork_access_app') THEN CREATE ROLE groundwork_access_app LOGIN; END IF; END $$")
  (let [ready (into (access/put-gates-on-tables tables scope-kinds) (conj access/access-tables access/sessions-table access/grants-table access/session-grants-table access/tokens-table access/outside-subjects-table))]
    (with-out-str @(:slow-part (postgres/migrate! owner-pool (test-settings/declare-tables-and-access ready tables scope-kinds) [] test-settings/migrate-options)))
    (postgres/grant-tables-to-role! owner-pool ready "groundwork_access_app"))
  (run-sql! owner-pool (str "INSERT INTO quotes VALUES ('" quote-anna "', ' Anna@Example.com', NULL), "
                            "('" quote-anna-pauls "', 'anna@example.com', '" paul "'), "
                            "('" quote-cara "', 'cara@example.com', NULL)")))

(defn- owners [pool]
  (set (map (juxt (comp str :quote/id) #(some-> % :quote/owner-id str))
            (postgres/find-rows pool (query "SELECT quote__id, quote__owner_id FROM quotes") {}))))

(deftest a-row-is-had-by-the-email-the-login-proved
  (if-not port
    (println "groundwork-access.my-email-test: skipped, ACCESS_TEST_PORT is not set")
    (let [owner-pool (test-settings/start-pool! (System/getenv "ACCESS_TEST_USER") 2)]
      (make-database! owner-pool)
      (let [app-pool (test-settings/start-pool! "groundwork_access_app" 4)
            ready    (access/put-access-into-handlers handlers {:pool app-pool :tables tables :scope-kinds scope-kinds
                                                                 :find-session-step (access/make-find-session-step app-pool settings) :hidden-fields {}})
            request  (fn [person options]
                       {:request-method :post
                        :headers (cond-> {"origin" "http://app.test"}
                                   person (assoc "cookie" (first (str/split (:set-cookie (access/sign-in! app-pool {:headers {}} person
                                                                                                           (merge {:settings settings :tables [] :session-flags #{} :session-lasts :session-days :outside-subjects {}}
                                                                                                                  options)))
                                                                            #";"))))})
            ask      (fn [req handler-name params]
                       (without-request-id (get (answer-message ready req {handler-name params} {:shaper shaper :log log})
                                                handler-name)))
            proven   (request anna {:verified-email "  ANNA@example.com "})
            unproven (request anna {})]
        (try
          (testing "her login proved her email: the quotes sent to it are hers to read, any case, trimmed"
            (is (= [(str quote-anna) (str quote-anna-pauls)] (ask proven :quotes/mine {}))))
          (testing "a login that proved no email, and nobody signed in, have none by email"
            (is (= [] (ask unproven :quotes/mine {})))
            (is (= (refusal :groundwork-access/signed-out) (ask (request nil {}) :quotes/mine {})) "nobody signed in")
            (is (= [] (ask (request anna {:verified-email nil}) :quotes/mine {})) "nil is none")
            (is (= [] (ask (request anna {:verified-email "   "}) :quotes/mine {})) "a blank one is none"))
          (testing "claiming for someone else: the row as it ends up isn't hers, so the gates refuse"
            (is (not= {:count 1} (ask proven :quotes/claim {:owner paul})))
            (is (= #{[(str quote-anna) nil] [(str quote-anna-pauls) (str paul)] [(str quote-cara) nil]} (owners owner-pool))))
          (testing "claiming: only the quote with her proven email and no owner yet becomes hers"
            (is (= {:count 0} (ask unproven :quotes/claim {:owner anna})) "no proven email: nothing to claim")
            (is (= {:count 1} (ask proven :quotes/claim {:owner anna})))
            (is (= #{[(str quote-anna) (str anna)] [(str quote-anna-pauls) (str paul)] [(str quote-cara) nil]} (owners owner-pool))
                "Paul's stays Paul's, Cara's stays nobody's"))
          (finally
            (postgres/stop-pool! app-pool)
            (postgres/stop-pool! owner-pool)))))))
