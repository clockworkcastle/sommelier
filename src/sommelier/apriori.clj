(ns sommelier.apriori
  "Finds frequent item sets with the Apriori algorithm and turns them into
  association rules (A -> C) with the usual measures.

  Pure functions: no database, no clock. A basket is a set of strings.")

(defn- min-count
  "The fewest baskets an item set must appear in to count as frequent."
  [min-support basket-count]
  (max 1 (long (Math/ceil (* min-support basket-count)))))

(defn- frequent
  "Keeps the candidates that appear in at least `needed` baskets.
  Returns a map of item set -> number of baskets containing it."
  [baskets candidates needed]
  (let [counts (reduce (fn [acc basket]
                         (reduce (fn [acc candidate]
                                   (if (every? basket candidate)
                                     (update acc candidate (fnil inc 0))
                                     acc))
                                 acc
                                 candidates))
                       {}
                       baskets)]
    (into {} (filter (fn [[_ n]] (>= n needed))) counts)))

(defn- next-candidates
  "Builds the size k+1 candidates from the frequent size k item sets. A
  candidate is kept only if every one of its size k subsets is frequent
  (the Apriori pruning step)."
  [previous]
  (let [sets (vec (keys previous))
        k+1 (inc (count (first sets)))]
    (set (for [i (range (count sets))
               j (range (inc i) (count sets))
               :let [union (into (nth sets i) (nth sets j))]
               :when (= k+1 (count union))
               :when (every? #(contains? previous (disj union %)) union)]
           union))))

(defn frequent-itemsets
  "Returns {:baskets n :itemsets {item-set count}} for every item set of
  size 1 to `max-size` that appears in at least `min-support` (a fraction
  between 0 and 1) of the baskets."
  [baskets {:keys [min-support max-size]}]
  (let [baskets (vec (keep #(not-empty (set %)) baskets))
        n (count baskets)
        needed (min-count min-support n)
        singles (frequent baskets
                          (set (for [basket baskets item basket] #{item}))
                          needed)]
    (loop [level singles
           size 1
           found singles]
      (if (or (empty? level) (>= size max-size))
        {:baskets n :itemsets found}
        (let [next-level (frequent baskets (next-candidates level) needed)]
          (recur next-level (inc size) (merge found next-level)))))))

(defn- splits
  "Every way to split an item set into a non-empty antecedent and a
  non-empty consequent."
  [itemset]
  (let [items (vec itemset)
        n (count items)]
    (for [mask (range 1 (dec (bit-shift-left 1 n)))]
      (let [antecedent (set (for [i (range n) :when (bit-test mask i)] (nth items i)))]
        [antecedent (reduce disj itemset antecedent)]))))

(defn rules
  "Turns frequent item sets into rules. Support is the share of baskets
  containing the antecedent and the consequent together. Conviction is nil
  when confidence is 1 (it would be infinite)."
  [{:keys [baskets itemsets]} {:keys [min-confidence]}]
  (let [n (double baskets)]
    (->> (for [[itemset together] itemsets
               :when (>= (count itemset) 2)
               [antecedent consequent] (splits itemset)
               :let [support (/ together n)
                     antecedent-support (/ (get itemsets antecedent) n)
                     consequent-support (/ (get itemsets consequent) n)
                     confidence (/ support antecedent-support)]
               :when (>= confidence min-confidence)]
           {:antecedent (vec (sort antecedent))
            :consequent (vec (sort consequent))
            :baskets together
            :support support
            :confidence confidence
            :lift (/ confidence consequent-support)
            :leverage (- support (* antecedent-support consequent-support))
            :conviction (when (< confidence 1.0)
                          (/ (- 1.0 consequent-support) (- 1.0 confidence)))})
         (sort-by (juxt (comp - :lift) (comp - :confidence) :antecedent :consequent))
         vec)))

(defn mine
  "Baskets in, rules out. Options: :min-support, :min-confidence, :max-size."
  [baskets options]
  (let [found (frequent-itemsets baskets options)]
    (assoc found :rules (rules found options))))
