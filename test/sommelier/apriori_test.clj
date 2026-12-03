(ns sommelier.apriori-test
  (:require [clojure.test :refer [deftest is testing]]
            [sommelier.apriori :as apriori]))

;; Worked by hand. 5 baskets:
;; beer 4, chips 4, nuts 3; beer+chips 3, beer+nuts 3, chips+nuts 2;
;; beer+chips+nuts 2.
(def baskets
  [#{"beer" "chips" "nuts"}
   #{"beer" "chips"}
   #{"beer" "nuts"}
   #{"chips"}
   #{"beer" "chips" "nuts"}])

(def options {:min-support 0.4 :min-confidence 0.0 :max-size 3})

(defn- close? [expected actual]
  (< (Math/abs (- (double expected) (double actual))) 1e-9))

(defn- rule [found antecedent consequent]
  (first (filter #(and (= antecedent (:antecedent %)) (= consequent (:consequent %)))
                 (:rules found))))

(deftest counts-frequent-itemsets
  (let [{:keys [baskets itemsets]} (apriori/frequent-itemsets baskets options)]
    (is (= 5 baskets))
    (is (= {#{"beer"} 4 #{"chips"} 4 #{"nuts"} 3
            #{"beer" "chips"} 3 #{"beer" "nuts"} 3 #{"chips" "nuts"} 2
            #{"beer" "chips" "nuts"} 2}
           itemsets))))

(deftest support-is-the-share-of-baskets-with-both-sides
  ;; The old Sommelier used min(antecedent, consequent) support, which
  ;; would have given 0.6 here.
  (let [r (rule (apriori/mine baskets options) ["chips"] ["nuts"])]
    (is (close? 0.4 (:support r)))
    (is (= 2 (:baskets r)))))

(deftest measures-match-the-hand-worked-numbers
  (let [found (apriori/mine baskets options)]
    (testing "chips -> nuts: weaker than chance"
      (let [r (rule found ["chips"] ["nuts"])]
        (is (close? 0.5 (:confidence r)))
        (is (close? (/ 0.5 0.6) (:lift r)))
        (is (close? -0.08 (:leverage r)))
        (is (close? 0.8 (:conviction r)))))
    (testing "beer -> nuts: stronger than chance"
      (let [r (rule found ["beer"] ["nuts"])]
        (is (close? 0.6 (:support r)))
        (is (close? 0.75 (:confidence r)))
        (is (close? 1.25 (:lift r)))
        (is (close? 0.12 (:leverage r)))
        (is (close? 1.6 (:conviction r)))))
    (testing "rules with more than one item on a side"
      (let [r (rule found ["beer" "nuts"] ["chips"])]
        (is (close? (/ 2.0 3.0) (:confidence r)))
        (is (close? (/ (/ 2.0 3.0) 0.8) (:lift r)))))
    (testing "conviction is nil when confidence is 1"
      (let [r (rule found ["nuts"] ["beer"])]
        (is (close? 1.0 (:confidence r)))
        (is (nil? (:conviction r)))))))

(deftest min-support-drops-rare-itemsets
  ;; 0.5 of 5 baskets rounds up to 3.
  (let [{:keys [itemsets]} (apriori/frequent-itemsets baskets (assoc options :min-support 0.5))]
    (is (contains? itemsets #{"beer" "nuts"}))
    (is (not (contains? itemsets #{"chips" "nuts"})))
    (is (not (contains? itemsets #{"beer" "chips" "nuts"})))))

(deftest max-size-limits-itemsets
  (let [{:keys [itemsets]} (apriori/frequent-itemsets baskets (assoc options :max-size 2))]
    (is (every? #(<= (count %) 2) (keys itemsets)))
    (is (contains? itemsets #{"chips" "nuts"}))))

(deftest min-confidence-drops-weak-rules
  (let [found (apriori/mine baskets (assoc options :min-confidence 0.7))]
    (is (seq (:rules found)))
    (is (every? #(>= (:confidence %) 0.7) (:rules found)))
    (is (nil? (rule found ["chips"] ["nuts"])))))

(deftest rules-are-sorted-strongest-lift-first
  (let [lifts (map :lift (:rules (apriori/mine baskets options)))]
    (is (= lifts (sort > lifts)))))

(deftest empty-input-gives-no-rules
  (is (= {:baskets 0 :itemsets {} :rules []} (apriori/mine [] options)))
  (is (= [] (:rules (apriori/mine [#{"tea"} #{}] options)))))
