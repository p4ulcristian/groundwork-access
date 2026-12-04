(ns groundwork-access.same-for-everyone-test
  "Which reads answer everyone alike: pure, no database."
  (:require
   [clojure.test :refer [deftest is testing]]
   [groundwork-access.api :as access]))

(def ^:private scope-kinds
  {:shop {:table   :shops
          :actions {:catalog/see #{:read} :orders/see #{:read} :orders/place #{:insert}
                    :reviews/see #{:read} :drafts/see #{:read} :stock/see #{:read}}
          :roles   {}}})

(def ^:private shops
  {:table :shops :columns [[:shop/id :uuid {:primary-key? true}]]})

(defn- table [k column access]
  {:table   k
   :columns [[(keyword (name k) "id") :uuid {:primary-key? true}]
             [(keyword (name k) "shop-id") :uuid {:references {:to :shop/id :on-delete :refuse :on-update :refuse :checked-at :statement}}]
             [column :uuid {:optional? true}]
             [(keyword (name k) "status") :string]]
   :access  access})

(def ^:private tables
  [shops
   (table :products :products/maker-id
          [{:allow :catalog/see :only :all-of-the-action :to :anyone :when [:= :products/status "published"]}
           {:allow :catalog/see :only :all-of-the-action :to [:member :products/shop-id]}])
   (table :orders :orders/customer-id
          [{:allow :orders/see :only :all-of-the-action :to [:me :orders/customer-id]}
           {:allow :orders/place :only :all-of-the-action :to :anyone :when [:= :orders/status "new"]}])
   (table :reviews :reviews/author-id
          [{:allow :reviews/see :only :all-of-the-action :to :anyone}
           {:allow :reviews/see :only :all-of-the-action :to [:me :reviews/author-id]}])
   (table :drafts :drafts/author-id
          [{:allow :drafts/see :only :all-of-the-action :to :signed-in}])
   (table :stock :stock/keeper-id
          [{:allow :stock/see :only :all-of-the-action :to [:member :stock/shop-id]}])])

(def ^:private handlers
  {:catalog/list        {:action :catalog/see :scope :no-scope}
   :catalog/list-of-shop {:action :catalog/see :scope [:shop :shop/id]}
   :orders/mine         {:action :orders/see :scope :no-scope}
   :orders/place!       {:action :orders/place :scope :no-scope}
   :reviews/list        {:action :reviews/see :scope :no-scope}
   :drafts/list         {:action :drafts/see :scope :no-scope}
   :stock/list          {:action :stock/see :scope :every-scope-holding-the-action}})

(deftest only-reads-anyone-gets-alike
  (let [alike (access/list-reads-the-same-for-everyone handlers {:tables tables :scope-kinds scope-kinds})]
    (is (= #{:catalog/list} alike))
    (testing "sorted, for a stable list"
      (is (sorted? alike)))
    (testing "a member's sentence counts nothing for a :no-scope handler"
      (is (contains? alike :catalog/list)))
    (testing "a handler acting in a scope: members see more there"
      (is (not (contains? alike :catalog/list-of-shop))))
    (testing "[:me …] adds the asker's own rows"
      (is (not (contains? alike :orders/mine)))
      (is (not (contains? alike :reviews/list)) "even beside an :anyone sentence"))
    (testing "an open write is never one"
      (is (not (contains? alike :orders/place!))))
    (testing ":signed-in depends on who asks"
      (is (not (contains? alike :drafts/list))))
    (testing "no open sentence at all"
      (is (not (contains? alike :stock/list))))))

(deftest no-handlers-none
  (is (= #{} (access/list-reads-the-same-for-everyone {} {:tables tables :scope-kinds scope-kinds}))))
