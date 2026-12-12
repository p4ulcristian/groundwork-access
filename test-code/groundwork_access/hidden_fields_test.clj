(ns groundwork-access.hidden-fields-test
  "Hidden fields: an order's customer and prices, seen only while holding
   :customers/read and :pricing/read where the handler acts. Paul owns
   shops A and B; Anna is Staff in A (orders only); Pia is a Pricer in A
   (orders and prices) and Staff in B; Carl, in no shop, is order A1's
   customer. Runs against Postgres when ACCESS_TEST_PORT is set; the
   walk and the start's refusals don't need it."
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [groundwork-access.test-answers :refer [answer-message refusal without-request-id]]
   [groundwork-postgres.api :as postgres]
   [groundwork-access.api :as access]
   [groundwork-access.hidden-fields :as hidden-fields]
   [groundwork-access.test-roles :refer [add-member!]]
   [groundwork-access.test-log :refer [log]]
   [groundwork-access.test-settings :as test-settings]
   [groundwork-access.test-shaper :refer [shaper]]
   [groundwork-steps.api :as steps]))

(def ^:private port test-settings/port)

;; -----------------------------------------------------------------------------
;; The app

(def ^:private scope-kinds
  (access/check-scope-kinds
   {:shop {:table :shops :parent nil :single? false
           :denies  [{:deny #{:customers/read} :session :impersonated}]   ; an admin acting as someone sees no customer
           :actions {:orders/see #{:read} :customers/read #{:read} :pricing/read #{:read}}
           :roles   {"Staff"  #{:orders/see}
                     "Pricer" #{:orders/see :pricing/read}}}}))

(def ^:private hidden {:customer/name :customers/read :customer/phone :customers/read :order/total :pricing/read})

(def ^:private shops
  {:table :shops :columns [[:shop/id :uuid {:primary-key? true}]]
   :indexes [] :uniques [] :checks [] :references [] :triggers [] :on-change nil})

(def ^:private orders
  {:table :orders
   :columns [[:order/id :uuid {:primary-key? true}]
             [:order/shop-id :uuid {:references {:to :shop/id :on-delete :refuse :on-update :refuse :checked-at :statement}}]
             [:order/customer-id :uuid {:optional? true}]]
   :indexes [{:columns [[:order/shop-id :ascending :nulls-last]] :method :btree :ops {} :unique? false :where nil}]
   :uniques [] :checks [] :references [] :triggers [] :on-change nil
   :access [{:allow :orders/see :only :all-of-the-action :to [:member :order/shop-id]}
            {:allow :orders/see :only :all-of-the-action :to [:me :order/customer-id]}]})

(def ^:private tables [shops orders])

(defn- id [n] (parse-uuid (format "00000000-0000-4000-8000-%012d" n)))

(def ^:private shop-a (id 1001))
(def ^:private shop-b (id 2002))
(def ^:private paul (id 1))
(def ^:private anna (id 2))
(def ^:private pia  (id 3))
(def ^:private carl (id 4))
(def ^:private order-a1 (id 11))
(def ^:private order-b1 (id 21))

(def ^:private settings {:cookie-name "app_session" :session-days 1 :visitor-session-days 1 :renew-after-minutes 60
                         :allowed-origin "http://app.test" :secure-cookie? false
                         :token-lead "app_" :token-shown-characters 10 :token-longest-days 30 :grant-longest-days 30 :outside-issuers []})

;; -----------------------------------------------------------------------------
;; Handlers: each answers the whole order; groundwork-access takes out what the asker doesn't see

(def ^:private order-shape
  [:map [:order/id :string]
   [:customer/name {:optional true} :string]
   [:order/total {:optional true} :int]
   [:order/lines [:vector [:map [:line/id :int] [:order/total {:optional true} :int]]]]])

(defn- whole-order [order-id]
  {:order/id (str order-id) :customer/name "Carl" :order/total 120
   :order/lines [{:line/id 1 :order/total 70} {:line/id 2 :order/total 50}]})

(defn- answer-with [f] {:name :answer :enter #(steps/add-answer-to-context % (f (:groundwork-steps/message-data %)))})

(defn- handler [where action params-shape answer-shape f]
  (merge where {:action action :params-shape params-shape :answer-shape answer-shape
                :refusals {} :rate-limit nil :run-steps-in nil :steps [(answer-with f)]}))

(def ^:private handlers
  {:orders/one     (handler {:record [:orders :order/id]} :orders/see [:map [:order/id :uuid]] order-shape
                            #(whole-order (:order/id %)))
   :orders/of-shop (handler {:scope [:shop :shop/id]} :orders/see [:map [:shop/id :uuid]] [:vector order-shape]
                            (fn [_] [(whole-order order-a1)]))
   :orders/all     (handler {:scope :every-scope-holding-the-action} :orders/see [:map] [:vector order-shape]
                            (fn [_] [(whole-order order-a1) (whole-order order-b1)]))
   :orders/mine    (handler {:scope :no-scope} :orders/see [:map] [:vector order-shape]
                            (fn [_] [(whole-order order-a1)]))})

(def ^:private seen    {:order/id (str order-a1) :customer/name "Carl" :order/total 120
                        :order/lines [{:line/id 1 :order/total 70} {:line/id 2 :order/total 50}]})
(def ^:private no-name (dissoc seen :customer/name))
(def ^:private neither {:order/id (str order-a1) :order/lines [{:line/id 1} {:line/id 2}]})

;; -----------------------------------------------------------------------------
;; The walk

(deftest the-walk-takes-out-the-named-keys-at-any-depth
  (let [answer {:order/id 1 :customer/name "Carl"
                :rows   [{:customer/phone "555" :x 1} (list {:order/total 3 :y 2}) #{{:order/total 4}}]
                :nested {:deeper {:customer/name "Carl" :kept nil}}}
        out    (hidden-fields/remove-hidden answer #{:customer/name :customer/phone :order/total})]
    (is (= {:order/id 1 :rows [{:x 1} [{:y 2}] #{{}}] :nested {:deeper {:kept nil}}} out))
    (is (not (contains? (get-in out [:nested :deeper]) :customer/name)) "the key is gone, not nil")
    (is (contains? (get-in out [:nested :deeper]) :kept) "a key not named stays, nil or not"))
  (let [answer {:order/id 1 :lines [{:line/id 1}] :more {:a [1 2 3]}}]
    (is (identical? answer (hidden-fields/remove-hidden answer #{:order/total}))
        "nothing to take out: the same object, nothing copied")))

(deftest an-answer-without-the-check-s-word-hides-every-named-field
  (let [fields-by-action (hidden-fields/find-fields-by-action hidden)
        context          {:groundwork-steps/answer (whole-order order-a1)}]
    (is (= neither (:groundwork-steps/answer (hidden-fields/hide-in-answer context fields-by-action)))
        "a step took :groundwork-access/hidden-fields out, or the check didn't run: every one hidden")
    (is (= (whole-order order-a1)
           (:groundwork-steps/answer (hidden-fields/hide-in-answer (assoc context :groundwork-access/hidden-fields #{}) fields-by-action))))
    (let [refused (steps/refuse {} :groundwork-access/not-found nil)]
      (is (= refused (hidden-fields/hide-in-answer refused fields-by-action)) "a refusal as it is"))))

(deftest what-is-hidden-from-whom
  (let [fields-by-action (hidden-fields/find-fields-by-action hidden)
        find             #(hidden-fields/find-hidden fields-by-action scope-kinds %1 %2 %3)]
    (is (= #{} (find [[:shop shop-a]] {[:shop shop-a] #{:orders/see :customers/read :pricing/read}} #{})) "every action held: nothing")
    (is (= #{:customer/name :customer/phone} (find [[:shop shop-a]] {[:shop shop-a] #{:orders/see :pricing/read}} #{})))
    (is (= #{:customer/name :customer/phone :order/total}
           (find [[:shop shop-a] [:shop shop-b]] {[:shop shop-a] #{:orders/see :pricing/read} [:shop shop-b] #{:orders/see}} #{}))
        "held in one of the scopes only: hidden")
    (is (= #{} (find [] {} #{})) "told no scope: nothing")
    (is (= #{:customer/name :customer/phone}
           (find [[:shop shop-a]] {[:shop shop-a] #{:orders/see :customers/read :pricing/read}} #{:impersonated}))
        "a session flag denying the action")))

;; -----------------------------------------------------------------------------
;; The start refuses

(defn- start-problems [handlers hidden]
  (try (access/put-access-into-handlers handlers {:pool (Object.) :tables tables :scope-kinds scope-kinds
                                                   :find-session-step {:name :no-session :enter identity} :hidden-fields hidden})
       []
       (catch clojure.lang.ExceptionInfo e (or (:problems (ex-data e)) (:errors (ex-data e))))))

(deftest the-start-refuses-bad-hidden-fields
  (is (= [] (start-problems handlers hidden)))
  (is (= [":hidden-fields names :order/margin to :pricing/see, which no scope kind has"
          ":orders/one: its :answer-shape requires :customer/name, a hidden field: make it {:optional true}, since an asker without :customers/read gets the answer without it"
          ":orders/of-shop: its :answer-shape requires :order/total, a hidden field: make it {:optional true}, since an asker without :pricing/read gets the answer without it"]
         (start-problems (-> handlers
                             (assoc-in [:orders/one :answer-shape] [:map [:order/id :string] [:customer/name :string]])
                             (assoc-in [:orders/of-shop :answer-shape] [:vector [:map [:lines [:vector [:map [:order/total :int]]]]]]))
                         (assoc hidden :order/margin :pricing/see)))
      "every problem at once, in the handlers' shapes at any depth")
  (is (= {:hidden-fields {:name ["should be a qualified keyword"]}} (start-problems handlers {:name :customers/read}))
      "named fields are namespaced keywords"))

;; -----------------------------------------------------------------------------
;; Against Postgres

(defn- query [text] (postgres/make-query-from-sql-text "a test statement" text))

(defn- run-sql! [pool text] (postgres/run-statement! pool (query text) {}))

(defn- make-database! [owner-pool]
  (run-sql! owner-pool "DROP SCHEMA IF EXISTS public CASCADE; CREATE SCHEMA public; DROP SCHEMA IF EXISTS groundwork_access CASCADE; DROP SCHEMA IF EXISTS groundwork_postgres CASCADE")
  (run-sql! owner-pool "DO $$ BEGIN IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'groundwork_access_app') THEN CREATE ROLE groundwork_access_app LOGIN; END IF; END $$")
  (let [ready (into (access/put-gates-on-tables tables scope-kinds) (conj access/access-tables access/sessions-table access/grants-table access/session-grants-table access/tokens-table access/outside-subjects-table))]
    (with-out-str @(:slow-part (postgres/migrate! owner-pool (test-settings/declare-tables-and-access ready tables scope-kinds) [] test-settings/migrate-options)))
    (postgres/grant-tables-to-role! owner-pool ready "groundwork_access_app"))
  (run-sql! owner-pool (str "INSERT INTO shops VALUES ('" shop-a "'), ('" shop-b "')"))
  (run-sql! owner-pool (str "INSERT INTO orders VALUES ('" order-a1 "', '" shop-a "', '" carl "'), ('" order-b1 "', '" shop-b "', NULL)"))
  (postgres/run-in-transaction! owner-pool {:read-only? false :log nil}
                                (fn [transaction]
                                  (access/add-scope! transaction scope-kinds :shop shop-a paul nil)
                                  (access/add-scope! transaction scope-kinds :shop shop-b paul nil)
                                  (add-member! transaction scope-kinds [:shop shop-a] anna #{"Staff"})
                                  (add-member! transaction scope-kinds [:shop shop-a] pia #{"Pricer"})
                                  (add-member! transaction scope-kinds [:shop shop-b] pia #{"Staff"}))))

(deftest an-answer-leaves-without-what-the-asker-may-not-see
  (if-not port
    (println "groundwork-access.hidden-fields-test: skipped, ACCESS_TEST_PORT is not set")
    (let [owner-pool (test-settings/start-pool! (System/getenv "ACCESS_TEST_USER") 2)]
      (make-database! owner-pool)
      (let [app-pool (test-settings/start-pool! "groundwork_access_app" 4)
            ready    (access/put-access-into-handlers handlers {:pool app-pool :tables tables :scope-kinds scope-kinds
                                                                 :find-session-step (access/make-find-session-step app-pool settings)
                                                                 :hidden-fields hidden})
            request  (fn [person flags]
                       {:request-method :post
                        :headers {"origin" "http://app.test"
                                  "cookie" (first (str/split (:set-cookie (access/sign-in! app-pool {:headers {}} person
                                                                                            {:settings settings :tables [] :session-flags flags :session-lasts :session-days :outside-subjects {}}))
                                                             #";"))}})
            ask      (fn ask
                       ([person handler-name params] (ask person #{} handler-name params))
                       ([person flags handler-name params]
                        (without-request-id (get (answer-message ready (request person flags) {handler-name params} {:shaper shaper :log log})
                                                 handler-name))))]
        (try
          (testing ":record: held in the record's shop"
            (is (= seen (ask paul :orders/one {:order/id order-a1})) "the Owner holds every action: nothing hidden")
            (is (= neither (ask anna :orders/one {:order/id order-a1})) "Staff: no customer, no prices, at any depth")
            (is (= no-name (ask pia :orders/one {:order/id order-a1})) "a Pricer: the prices")
            (is (= seen (ask carl :orders/one {:order/id order-a1})) "the customer, by [:me …]: his own order, whole")
            (is (= (refusal :groundwork-access/not-found) (ask anna :orders/one {:order/id order-b1})) "a refusal as it is"))

          (testing ":scope [kind param]: held in the scope it names"
            (is (= [no-name] (ask pia :orders/of-shop {:shop/id shop-a})))
            (is (= [neither] (ask pia :orders/of-shop {:shop/id shop-b})) "Staff in B: no prices there"))

          (testing ":every-scope-holding-the-action: held in every one of them"
            (is (= [seen (assoc seen :order/id (str order-b1))] (ask paul :orders/all {})))
            (is (= [neither (assoc neither :order/id (str order-b1))] (ask pia :orders/all {}))
                "prices in A, not in B: the answer mixes them, so hidden in both"))

          (testing ":no-scope: only open sentences and the asker's own rows; nothing hidden"
            (is (= [seen] (ask carl :orders/mine {}))))

          (testing "a session flag denying the action hides its fields"
            (is (= no-name (ask paul #{:impersonated} :orders/one {:order/id order-a1}))))
          (finally
            (postgres/stop-pool! app-pool)
            (postgres/stop-pool! owner-pool)))))))
