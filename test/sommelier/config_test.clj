(ns sommelier.config-test
  (:require [clojure.test :refer [deftest is]]
            [sommelier.config :as config]))

(def mapped
  "{:db \"jdbc:sqlite:shop.db\"
    :source {:table \"order_lines\" :basket \"order_id\" :item \"sku\" :date \"ordered_at\"}}")

(deftest fills-in-defaults
  (let [c (config/parse mapped)]
    (is (= [] (config/problems c)))
    (is (= 90 (:window-days c)))
    (is (= "sommelier_rules" (get-in c [:output :table])))))

(deftest keeps-the-users-values
  (let [c (config/parse "{:db \"x\" :min-support 0.05 :output {:table \"shop.rules\"}
                          :source {:query \"SELECT 1\"} :window-days nil}")]
    (is (= 0.05 (:min-support c)))
    (is (= "shop.rules" (get-in c [:output :table])))
    (is (= [] (config/problems c)))))

(deftest rejects-names-that-could-inject-sql
  (is (not (config/identifier? "orders; DROP TABLE users")))
  (is (not (config/identifier? "a.b.c")))
  (is (config/identifier? "shop.order_lines"))
  (is (seq (config/problems (config/parse "{:db \"x\" :source {:table \"t;--\" :basket \"b\" :item \"i\"} :window-days nil}")))))

(deftest window-needs-a-date
  (is (some #(re-find #":window-days needs" %)
            (config/problems (config/parse "{:db \"x\" :source {:table \"t\" :basket \"b\" :item \"i\"}}")))))

(deftest query-with-window-needs-one-placeholder
  (is (seq (config/problems (config/parse "{:db \"x\" :source {:query \"SELECT order_id AS basket, sku AS item FROM t\"}}"))))
  (is (= [] (config/problems (config/parse "{:db \"x\" :source {:query \"SELECT order_id AS basket, sku AS item FROM t WHERE at >= ?\"}}")))))

(deftest checks-the-numbers
  (let [problems (config/problems (config/parse (str "{:db \"x\" :source {:query \"q\"} :window-days nil"
                                                     " :min-support 0 :min-confidence 2 :max-size 1}")))]
    (is (= 3 (count problems)))))

(deftest reads-secrets-from-the-environment
  (let [path (System/getenv "PATH")]
    (is (= path (:db (config/parse "{:db #env \"PATH\"}")))))
  (is (thrown? Exception
               (config/parse "{:db #env \"SOMMELIER_SURELY_NOT_SET_123\"}"))))
