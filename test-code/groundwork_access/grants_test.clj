(ns groundwork-access.grants-test
  "Grants (decisions/2026-12-12-a-link-that-grants-is-a-grant.md): a link
   that lets its holder do one action on one row. Given only by who holds
   it, taken once into a session, held by the same check and gates as any
   sentence, revoked at once, carried through sign-in. Anna is Staff in
   shop A, Bob in shop B; a visitor fills a cart. Runs against Postgres
   when ACCESS_TEST_PORT is set; the rest doesn't need it."
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [groundwork-access.api :as access]
   [groundwork-access.grants :as grants]
   [groundwork-access.test-answers :refer [answer-message refusal without-request-id]]
   [groundwork-access.test-log :refer [log]]
   [groundwork-access.test-roles :refer [add-member!]]
   [groundwork-access.test-settings :as test-settings]
   [groundwork-access.test-shaper :refer [shaper]]
   [groundwork-postgres.api :as postgres]
   [groundwork-steps.api :as steps])
  (:import
   (java.time Duration Instant)))

(def ^:private port test-settings/port)

(def ^:private settings {:cookie-name "app_session" :session-days 1 :visitor-session-days 1 :renew-after-minutes 60
                         :allowed-origin "http://app.test" :secure-cookie? false
                         :token-lead "shop_" :token-shown-characters 11 :token-longest-days 90 :grant-longest-days 30
                         :outside-issuers []})

(def ^:private scope-kinds
  (access/check-scope-kinds
   {:shop {:table :shops :parent nil :single? false
           :denies  []
           :actions {:orders/see #{:read} :orders/edit #{:read :insert :update} :carts/fill #{:read :update}}
           :roles   {"Staff" #{:orders/see :orders/edit}}}}))

(def ^:private shops
  {:table :shops :columns [[:shop/id :uuid {:primary-key? true}]]
   :indexes [] :uniques [] :checks [] :references [] :triggers [] :on-change nil :access :public})

(def ^:private orders
  {:table :orders
   :columns [[:order/id :uuid {:primary-key? true}]
             [:order/shop-id :uuid {:references {:to :shop/id :on-delete :refuse :on-update :refuse :checked-at :statement}}]]
   :indexes [{:columns [[:order/shop-id :ascending :nulls-last]] :method :btree :ops {} :unique? false :where nil}]
   :uniques [] :checks [] :references [] :triggers [] :on-change nil
   :access [{:allow #{:orders/see :orders/edit} :only :all-of-the-action :to [:member :order/shop-id]}
            ;; whoever holds a grant to see this order
            {:allow :orders/see :only :all-of-the-action :to :granted}]})

(def ^:private lines
  {:table :lines
   :columns [[:line/id :uuid {:primary-key? true}]
             [:line/order-id :uuid {:references {:to :order/id :on-delete :refuse :on-update :refuse :checked-at :statement}}]]
   :indexes [{:columns [[:line/order-id :ascending :nulls-last]] :method :btree :ops {} :unique? false :where nil}]
   :uniques [] :checks [] :references [] :triggers [] :on-change nil
   :access [{:allow :orders/see :only :all-of-the-action :via {:table :orders :match {:line/order-id :order/id} :to [:member :order/shop-id :orders/see]}}
            ;; an order's lines, to whoever holds a grant to see the order
            {:allow :orders/see :only :all-of-the-action :via {:table :orders :match {:line/order-id :order/id} :to [:granted :orders/see]}}]})

(def ^:private carts
  {:table :carts
   :columns [[:cart/id :uuid {:primary-key? true}]
             [:cart/visitor-id :uuid {:optional? true}]
             [:cart/person-id :uuid {:optional? true}]]
   :indexes [{:columns [[:cart/visitor-id :ascending :nulls-last]] :method :btree :ops {} :unique? false :where nil}
             {:columns [[:cart/person-id :ascending :nulls-last]] :method :btree :ops {} :unique? false :where nil}]
   :uniques [] :checks [] :references [] :triggers [] :on-change nil
   :visitor {:column :cart/visitor-id :moves-to :cart/person-id}
   :access [{:allow :carts/fill :only :all-of-the-action :to [:me :cart/visitor-id]}
            {:allow :carts/fill :only :all-of-the-action :to [:me :cart/person-id]}
            {:allow :carts/fill :only :all-of-the-action :to :granted}]})

(def ^:private tables [shops orders lines carts])

(defn- id [n] (parse-uuid (format "00000000-0000-4000-8000-%012d" n)))

(def ^:private shop-a (id 1001))
(def ^:private shop-b (id 2002))
(def ^:private order-a (id 501))
(def ^:private order-b (id 502))
(def ^:private line-a (id 601))
(def ^:private line-b (id 602))
(def ^:private cart (id 701))
(def ^:private paul (id 1))
(def ^:private anna (id 2))
(def ^:private bob  (id 3))

(defn- query [text] (postgres/make-query-from-sql-text "a test statement" text))

(defn- answer-with [f] {:name :answer :enter #(steps/add-answer-to-context % (f (:groundwork-access/transaction %) (:groundwork-steps/message-data %)))})

(def ^:private handlers
  {:orders/one     {:action :orders/see :record [:orders :order/id]
                    :params-shape [:map [:order/id :uuid]] :answer-shape [:map [:order/id :uuid]]
                    :refusals {} :rate-limit nil :run-steps-in nil
                    :steps [(answer-with (fn [_ data] (select-keys data [:order/id])))]}
   ;; :no-scope: open sentences and grants of :orders/see count; the gates say which rows
   :orders/granted {:action :orders/see :scope :no-scope
                    :params-shape [:map] :answer-shape [:map [:orders [:vector :uuid]] [:lines [:vector :uuid]]]
                    :refusals {} :rate-limit nil :run-steps-in nil
                    :steps [(answer-with (fn [t _] {:orders (mapv :order/id (postgres/find-rows t (query "SELECT order__id FROM orders ORDER BY order__id") {}))
                                                    :lines  (mapv :line/id (postgres/find-rows t (query "SELECT line__id FROM lines ORDER BY line__id") {}))}))]}})

;; -----------------------------------------------------------------------------
;; Without Postgres

(deftest the-grant-setting-is-required
  (let [errors #(try (access/make-find-session-step nil %) nil (catch clojure.lang.ExceptionInfo e (ex-data e)))]
    (is (= #{:grant-longest-days} (set (keys (:errors (errors (dissoc settings :grant-longest-days)))))))))

(deftest a-grant-s-text-is-26-base32-characters
  (let [texts (repeatedly 200 grants/make-grant-text)]
    (is (every? #(re-matches #"[A-Z2-7]{26}" %) texts) "capitals and 2-7: a QR's alphanumeric mode")
    (is (= 200 (count (set texts))))
    (is (= (first texts) (grants/read-grant-text (str " " (str/lower-case (first texts)) " "))) "read in any case")
    (is (nil? (grants/read-grant-text "SHORT")))
    (is (nil? (grants/read-grant-text (str (subs (first texts) 1) "1"))) "1 is no base32 character")))

(deftest a-granted-sentence-is-checked
  (let [problems #(try (access/make-sql-conditions % scope-kinds) nil
                       (catch clojure.lang.ExceptionInfo e (str/join "\n" (:problems (ex-data e)))))]
    (is (nil? (problems tables)))
    (is (re-find #"one :uuid primary key"
                 (problems [shops (assoc orders :columns [[:order/id :string {:primary-key? true}]
                                                          [:order/shop-id :uuid {:references {:to :shop/id :on-delete :refuse :on-update :refuse :checked-at :statement}}]])])))
    (is (re-find #"names the action granted on the related row"
                 (problems [shops orders (assoc-in lines [:access 1 :via :to] :granted)]))
        "a via's function serves every action: it says which one's grant")
    (is (re-find #":nothing/here is no scope kind's action"
                 (problems [shops (assoc-in orders [:access 1 :to] [:granted :nothing/here])])))))

(deftest a-granted-read-is-not-the-same-for-everyone
  (is (= #{} (access/list-reads-the-same-for-everyone
              {:orders/granted (:orders/granted handlers)}
              {:tables [shops (assoc orders :access [{:allow :orders/see :only #{:read} :to :anyone}
                                                     {:allow :orders/see :only :all-of-the-action :to :granted}])]
               :scope-kinds scope-kinds}))
      "a grant adds the holder's own rows"))

;; -----------------------------------------------------------------------------
;; Against Postgres

(defn- run-sql! [pool text] (postgres/run-statement! pool (query text) {}))

(defn- make-database! [owner-pool]
  (run-sql! owner-pool "DROP SCHEMA IF EXISTS public CASCADE; CREATE SCHEMA public; DROP SCHEMA IF EXISTS groundwork_access CASCADE; DROP SCHEMA IF EXISTS groundwork_postgres CASCADE")
  (run-sql! owner-pool "DO $$ BEGIN IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'groundwork_access_app') THEN CREATE ROLE groundwork_access_app LOGIN; END IF; END $$")
  (let [ready (into (access/put-gates-on-tables tables scope-kinds)
                    (conj access/access-tables access/sessions-table access/grants-table access/session-grants-table
                          access/tokens-table access/outside-subjects-table))]
    (with-out-str @(:slow-part (postgres/migrate! owner-pool (test-settings/declare-tables-and-access ready tables scope-kinds) [] test-settings/migrate-options)))
    (postgres/grant-tables-to-role! owner-pool ready "groundwork_access_app"))
  (run-sql! owner-pool (str "INSERT INTO shops VALUES ('" shop-a "'), ('" shop-b "')"))
  (run-sql! owner-pool (str "INSERT INTO orders VALUES ('" order-a "', '" shop-a "'), ('" order-b "', '" shop-b "')"))
  (run-sql! owner-pool (str "INSERT INTO lines VALUES ('" line-a "', '" order-a "'), ('" line-b "', '" order-b "')"))
  (postgres/run-in-transaction! owner-pool {:read-only? false :log nil}
                                (fn [transaction]
                                  (access/add-scope! transaction scope-kinds :shop shop-a paul nil)
                                  (access/add-scope! transaction scope-kinds :shop shop-b paul nil)
                                  (add-member! transaction scope-kinds [:shop shop-a] anna #{"Staff"})
                                  (add-member! transaction scope-kinds [:shop shop-b] bob #{"Staff"}))))

(defn- in-days [days] (.plus (Instant/now) (Duration/ofDays days)))

(defn- refusal-of [f]
  (try (f) nil (catch clojure.lang.ExceptionInfo e (select-keys (ex-data e) [:type :reason]))))

(defn- cookie-part [set-cookie] (first (str/split set-cookie #";")))

(deftest grants-against-postgres
  (if-not port
    (println "groundwork-access.grants-test: skipped, ACCESS_TEST_PORT is not set")
    (let [owner-pool (test-settings/start-pool! (System/getenv "ACCESS_TEST_USER") 2)]
      (make-database! owner-pool)
      (let [app-pool  (test-settings/start-pool! "groundwork_access_app" 4)
            step      (access/make-find-session-step app-pool settings)
            ready     (access/put-access-into-handlers handlers {:pool app-pool :tables tables :scope-kinds scope-kinds
                                                                 :find-session-step step :hidden-fields {}})
            cookie-of (fn [person flags]
                        (cookie-part (:set-cookie (access/sign-in! app-pool {:headers {}} person
                                                                    {:settings settings :tables tables :session-flags flags
                                                                     :session-lasts :session-days :outside-subjects {}}))))
            browser   (fn [cookie] {:request-method :post :headers (cond-> {"origin" "http://app.test"} cookie (assoc "cookie" cookie))})
            give!     (fn [request action row & [{:keys [days takers] :or {days 1 takers 1}}]]
                        (postgres/run-in-transaction! app-pool {:read-only? false :log nil}
                                                      #(access/make-grant! % request {:settings settings :tables tables :scope-kinds scope-kinds
                                                                                      :action action :row row :ends-at (in-days days) :takers takers})))
            take!     (fn [request text] (access/take-grant! app-pool request settings text))
            ask       (fn [request handler-name params]
                        (without-request-id (get (answer-message ready request {handler-name params} {:shaper shaper :log log}) handler-name)))
            anna-in   (browser (cookie-of anna #{}))]
        (testing "a grant is given only by who holds the action on the row"
          (let [{:keys [grant-id text ends-at]} (give! anna-in :orders/see [:orders order-a])]
            (is (uuid? grant-id))
            (is (re-matches #"[A-Z2-7]{26}" text))
            (is (inst? ends-at))
            (is (= [{:grant/fingerprint (grants/turn-text-into-fingerprint text) :grant/takers-left 1}]
                   (postgres/find-rows owner-pool (query "SELECT grant__fingerprint, grant__takers_left FROM groundwork_access.grants") {}))
                "only its SHA-256 kept"))
          (is (nil? (give! anna-in :orders/see [:orders order-b])) "B's order is not hers to give")
          (is (= {:type :groundwork-access/bad-grant}
                 (refusal-of #(give! anna-in :orders/edit [:orders order-a])))
              "no sentence gives :granted :orders/edit: it could never mean anything")
          (is (= {:type :groundwork-access/bad-grant-end} (refusal-of #(give! anna-in :orders/see [:orders order-a] {:days 31}))) "past :grant-longest-days")
          (is (= {:type :groundwork-access/no-grant-for-asker :reason :nobody} (refusal-of #(give! (browser nil) :orders/see [:orders order-a]))))
          (is (= {:type :groundwork-access/no-grant-for-asker :reason :session-flags}
                 (refusal-of #(give! (browser (cookie-of anna #{:impersonated})) :orders/see [:orders order-a])))))

        (testing "taken once into a session: the phone, with no session, gets a visitor's"
          (let [{:keys [text]} (give! anna-in :orders/see [:orders order-a])
                taken          (take! {:request-method :get :headers {}} text)
                phone          (browser (cookie-part (:set-cookie taken)))]
            (is (= {:action :orders/see :table :orders :row-id order-a} (select-keys taken [:action :table :row-id])))
            (is (some? (:set-cookie taken)) "a visitor session, its cookie to send")
            (testing "held by the check and the gates: that order, its lines, nothing else"
              (is (= {:order/id (str order-a)} (ask phone :orders/one {:order/id order-a})))
              (is (= (refusal :groundwork-access/signed-out) (ask phone :orders/one {:order/id order-b}))
                  "a visitor's refusal tells nothing of the row")
              (is (= {:orders [(str order-a)] :lines [(str line-a)]} (ask phone :orders/granted {}))
                  "a :no-scope handler counts the grant; the gates and the :via's [:granted …] give its rows"))
            (testing "a second session can't take a one-taker grant; the same one takes it again"
              (is (nil? (take! {:request-method :get :headers {}} text)))
              (is (= (:grant-id taken) (:grant-id (take! {:request-method :get :headers {"cookie" (get-in phone [:headers "cookie"])}} text))))
              (is (zero? (:grant/takers-left (postgres/find-one-row owner-pool (query "SELECT grant__takers_left FROM groundwork_access.grants WHERE grant__id = param('grant/id')") {:grant/id (:grant-id taken)})))))
            (testing "its holder can't give it on: a grant gives what the giver holds by the sentences"
              (is (nil? (give! phone :orders/see [:orders order-a]))))
            (testing "listed by its giver, never the text; revoked at once"
              (let [listed (access/list-grants app-pool anna-in settings)]
                (is (= 2 (count listed)))
                (is (= #{:grant-id :action :table :row-id :takers-left :held-by :created-at :ends-at} (set (keys (first listed)))))
                (is (= 1 (:held-by (first (filter #(= (:grant-id taken) (:grant-id %)) listed))))))
              (is (false? (access/revoke-grant! app-pool (browser (cookie-of bob #{})) settings (:grant-id taken))) "only the giver's own")
              (is (true? (access/revoke-grant! app-pool anna-in settings (:grant-id taken))))
              (is (= (refusal :groundwork-access/signed-out) (ask phone :orders/granted {}))
                  "the phone lets go at once: a visitor holding no grant of the action"))))

        (testing "a wrong or ended text takes nothing and starts no session"
          (let [before (count (postgres/find-rows owner-pool (query "SELECT session__fingerprint FROM groundwork_access.sessions") {}))]
            (is (nil? (take! {:request-method :get :headers {}} "AAAAAAAAAAAAAAAAAAAAAAAAAA")))
            (is (nil? (take! {:request-method :get :headers {}} "not one")))
            (is (= before (count (postgres/find-rows owner-pool (query "SELECT session__fingerprint FROM groundwork_access.sessions") {})))))
          (is (nil? (take! {:request-method :get :headers {"authorization" "Bearer shop_x"}} (:text (give! anna-in :orders/see [:orders order-a]))))
              "a token holds no session"))

        (testing "a visitor gives on their own row; :any takers; sign-in carries what a session took and gave"
          (let [{:keys [visitor-id set-cookie]} (access/start-visitor-session! app-pool {:headers {}} settings)
                computer (browser (cookie-part set-cookie))
                _        (run-sql! owner-pool (str "INSERT INTO carts (cart__id, cart__visitor_id) VALUES ('" cart "', '" visitor-id "')"))
                {:keys [text grant-id]} (give! computer :carts/fill [:carts cart] {:takers :any})
                phone    (take! {:request-method :get :headers {}} text)
                other    (take! {:request-method :get :headers {}} text)
                phone-in (cookie-part (:set-cookie (access/sign-in! app-pool {:headers {"cookie" (cookie-part (:set-cookie phone))}} bob
                                                                     {:settings settings :tables tables :session-flags #{}
                                                                      :session-lasts :session-days :outside-subjects {}})))]
            (is (some? other) ":any: another session takes it too")
            (is (= 1 (count (postgres/find-rows owner-pool (query (str "SELECT 1 AS found FROM groundwork_access.session_grants sg JOIN groundwork_access.sessions s ON s.session__fingerprint = sg.session_grant__session_fingerprint WHERE s.session__person_id = '" bob "'")) {})))
                "the phone signed in as Bob: its new session holds the grant")
            (is (some? phone-in))
            (access/sign-in! app-pool {:headers {"cookie" (get-in computer [:headers "cookie"])}} paul
                             {:settings settings :tables tables :session-flags #{} :session-lasts :session-days :outside-subjects {}})
            (is (= [{:grant/person-id paul :grant/visitor-id nil}]
                   (postgres/find-rows owner-pool (query "SELECT grant__person_id, grant__visitor_id FROM groundwork_access.grants WHERE grant__id = param('grant/id')") {:grant/id grant-id}))
                "the computer signed in as Paul: the grant it gave is his to list and revoke")))

        (testing "ended grants are forgotten"
          (run-sql! owner-pool "UPDATE groundwork_access.grants SET grant__ends_at = now() - interval '1 second'")
          (is (pos? (access/delete-ended-grants! app-pool)))
          (is (empty? (postgres/find-rows owner-pool (query "SELECT grant__id FROM groundwork_access.grants") {}))))))))
