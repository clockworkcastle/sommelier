(ns sommelier.demo
  "A shop to try Sommelier on: `java -jar sommelier.jar demo` makes a small SQLite database of 1,000 orders where
  some items clearly go together (pasta and sauce, nappies and wipes, beer and crisps...), runs Sommelier on it,
  and prints the strongest rules. The orders are the same every time (a fixed seed)."
  (:refer-clojure :exclude [run!])
  (:require [clojure.data.json :as json]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [next.jdbc :as jdbc]
            [next.jdbc.result-set :as rs]
            [sommelier.config :as config]
            [sommelier.core :as core])
  (:import (java.util Locale Random)))

(def order-count 1000)

(defn- chance?
  [^Random r p]
  (< (.nextDouble r) p))

(defn basket
  "One order's items, from habits most shops would recognise (some orders come out empty)."
  [^Random r]
  (let [bread (chance? r 0.5)
        butter (chance? r (if bread 0.6 0.1))
        jam (chance? r (if (and bread butter) 0.4 0.03))
        pasta (chance? r 0.25)
        sauce (chance? r (if pasta 0.7 0.05))
        parmesan (chance? r (if (and pasta sauce) 0.5 0.02))
        beer (chance? r 0.2)
        crisps (chance? r (if beer 0.6 0.1))
        nappies (chance? r 0.08)
        wipes (chance? r (if nappies 0.75 0.03))
        tea (chance? r 0.3)
        biscuits (chance? r (if tea 0.35 0.1))
        milk (chance? r 0.45)
        bananas (chance? r 0.3)]
    (cond-> []
      bread (conj "bread") butter (conj "butter") jam (conj "jam")
      pasta (conj "pasta") sauce (conj "pasta sauce") parmesan (conj "parmesan")
      beer (conj "beer") crisps (conj "crisps")
      nappies (conj "nappies") wipes (conj "baby wipes")
      tea (conj "tea") biscuits (conj "biscuits")
      milk (conj "milk") bananas (conj "bananas"))))

(defn shop!
  "Makes the shop's order_lines table (order_id, sku) in a new SQLite file at `path`, replacing any there."
  [path]
  (io/delete-file path true)
  (let [ds (jdbc/get-datasource (str "jdbc:sqlite:" path))
        r (Random. 42)
        rows (for [order (range 1 (inc order-count))
                   sku (basket r)]
               [order sku])]
    (jdbc/execute! ds ["CREATE TABLE order_lines (order_id INTEGER, sku TEXT)"])
    (jdbc/with-transaction [tx ds]
      (doseq [[order sku] rows]
        (jdbc/execute! tx ["INSERT INTO order_lines (order_id, sku) VALUES (?, ?)" order sku])))
    ds))

(defn config-for
  "The config the demo runs with: every order (no date window), pairs only (A -> B, the clearest to read), seen in 2%
  of orders and right 30% of the time."
  [path]
  (let [c (merge config/defaults
                 {:db (str "jdbc:sqlite:" path)
                  :source {:table "order_lines" :basket "order_id" :item "sku"}
                  :window-days nil
                  :min-support 0.02
                  :min-confidence 0.3
                  :max-size 2})]
    (assert (empty? (config/problems c)) (str (config/problems c)))
    c))

(defn top-rules
  "The strongest rules in the output table, by lift, each habit once (\"nappies -> baby wipes\" without \"baby wipes ->
  nappies\": the surer way round): [{:antecedent [..] :consequent [..] :confidence :lift :support}]."
  [ds n]
  (let [rules (map (fn [row] (-> row
                                 (update :antecedent json/read-str)
                                 (update :consequent json/read-str)))
                   (jdbc/execute! ds [(str "SELECT antecedent, consequent, confidence, lift, support FROM sommelier_rules "
                                           "ORDER BY lift DESC, confidence DESC")]
                                  {:builder-fn rs/as-unqualified-lower-maps}))
        items (fn [rule] (set (concat (:antecedent rule) (:consequent rule))))
        surest (vals (reduce (fn [acc rule]
                               (update acc (items rule) #(if (and % (>= (:confidence %) (:confidence rule))) % rule)))
                             {} rules))]
    (take n (sort-by (juxt (comp - :lift) (comp - :confidence)) surest))))

(defn rule-line
  "One rule as a line people can read: \"pasta, pasta sauce -> parmesan  (lift 3.9, right 52%, in 9% of orders)\"."
  [{:keys [antecedent consequent confidence lift support]}]
  (String/format Locale/ROOT "%s -> %s  (lift %.1f, right %d%%, in %d%% of orders)"
          (to-array [(str/join ", " antecedent) (str/join ", " consequent)
                     (double lift) (Math/round (* 100.0 (double confidence))) (Math/round (* 100.0 (double support)))])))

(defn run!
  "Makes the shop at `path`, runs Sommelier on it, and returns {:summary .. :top [rules]}."
  [path]
  (let [ds (shop! path)
        summary (core/run! (config-for path))]
    {:summary summary :top (top-rules ds 8)}))

(defn print!
  "The demo for people: runs it and prints what it found and how to look further."
  [path]
  (let [{:keys [summary top]} (run! path)]
    (println (str "Made a shop of " order-count " orders in " path " and ran Sommelier on it."))
    (println (str "Found " (:rules summary) " rules in " (:baskets summary) " baskets. The strongest:"))
    (println)
    (doseq [rule top]
      (println (str "  " (rule-line rule))))
    (println)
    (println "Lift: how many times more likely than chance. Right: how often the rule held.")
    (println (str "All of them are in the sommelier_rules table of " path " (open it with any SQLite tool)."))))
