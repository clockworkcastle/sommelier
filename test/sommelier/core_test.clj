(ns sommelier.core-test
  "The whole job against a real SQLite file: read the mapped table, keep
  only the window, write the rules table, and replace it on the next run."
  (:require [clojure.data.json :as json]
            [clojure.test :refer [deftest is testing]]
            [next.jdbc :as jdbc]
            [next.jdbc.result-set :as rs]
            [sommelier.config :as config]
            [sommelier.core :as core])
  (:import (java.io File)
           (java.time Instant)))

(def now (Instant/parse "2026-12-03T12:00:00Z"))

(defn- temp-db []
  (let [f (File/createTempFile "sommelier" ".db")]
    (.deleteOnExit f)
    (str "jdbc:sqlite:" (.getAbsolutePath f))))

(defn- shop!
  "Five recent orders (the beer/chips/nuts example) and one old order that
  falls outside a 30 day window."
  [url]
  (let [ds (jdbc/get-datasource url)]
    (jdbc/execute! ds ["CREATE TABLE order_lines (order_id INTEGER, sku TEXT, ordered_at TEXT)"])
    (doseq [[order sku at] [[1 "beer" "2026-12-01 10:00:00"] [1 "chips" "2026-12-01 10:00:00"]
                            [1 "nuts" "2026-12-01 10:00:00"] [2 "beer" "2026-11-30 09:00:00"]
                            [2 "chips" "2026-11-30 09:00:00"] [3 "beer" "2026-11-29 18:00:00"]
                            [3 "nuts" "2026-11-29 18:00:00"] [4 "chips" "2026-11-28 12:00:00"]
                            [5 "beer" "2026-11-20 08:00:00"] [5 "chips" "2026-11-20 08:00:00"]
                            [5 "nuts" "2026-11-20 08:00:00"]
                            [6 "tea" "2026-08-01 08:00:00"] [6 "cake" "2026-08-01 08:00:00"]
                            [7 nil "2026-12-01 08:00:00"]]]
      (jdbc/execute! ds ["INSERT INTO order_lines VALUES (?, ?, ?)" order sku at]))
    ds))

(defn- config-for [url]
  (config/parse (str "{:db " (pr-str url)
                     " :source {:table \"order_lines\" :basket \"order_id\" :item \"sku\" :date \"ordered_at\"}"
                     " :date-type :text :window-days 30"
                     " :min-support 0.4 :min-confidence 0.5}")))

(defn- rules-table [ds]
  (jdbc/execute! ds ["SELECT * FROM sommelier_rules ORDER BY lift DESC, antecedent, consequent"]
                 {:builder-fn rs/as-unqualified-maps}))

(deftest runs-the-whole-job
  (let [url (temp-db)
        ds (shop! url)
        c (config-for url)]
    (is (= [] (config/problems c)))
    (let [summary (core/run! c now)
          rows (rules-table ds)]
      (testing "only orders inside the window are read (order 6 is too old)"
        (is (= 5 (:baskets summary)))
        (is (not-any? #(re-find #"tea|cake" (str (:antecedent %) (:consequent %))) rows)))
      (testing "rules are written with JSON item lists and every measure"
        (is (= (:rules summary) (count rows)))
        (let [r (first (filter #(and (= ["beer"] (json/read-str (:antecedent %)))
                                     (= ["nuts"] (json/read-str (:consequent %))))
                               rows))]
          (is (some? r))
          (is (= 1 (:antecedent_size r)))
          (is (= 3 (:baskets r)))
          (is (< (Math/abs (- 1.25 (:lift r))) 1e-9))
          (is (= (str now) (:generated_at r)))))
      (testing "a second run replaces the rules instead of adding to them"
        (core/run! c now)
        (is (= (count rows) (count (rules-table ds))))))))

(deftest a-custom-query-works-too
  (let [url (temp-db)
        ds (shop! url)
        c (config/parse (str "{:db " (pr-str url)
                             " :source {:query \"SELECT order_id AS basket, sku AS item FROM order_lines WHERE ordered_at >= ? AND sku <> 'nuts'\"}"
                             " :date-type :text :window-days 30 :min-support 0.4 :min-confidence 0.5"
                             " :output {:table \"pairs\"}}"))]
    (is (= [] (config/problems c)))
    (let [summary (core/run! c now)]
      (is (= "pairs" (:table summary)))
      (is (pos? (:rules summary)))
      (is (empty? (jdbc/execute! ds ["SELECT * FROM pairs WHERE antecedent LIKE '%nuts%' OR consequent LIKE '%nuts%'"]))))))

(deftest mine-works-without-a-database
  (is (seq (:rules (core/mine [#{"a" "b"} #{"a" "b"} #{"a"}] {:min-support 0.5})))))
