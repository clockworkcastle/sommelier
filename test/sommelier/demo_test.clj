(ns sommelier.demo-test
  "The demo shop finds the habits it was made with, the same way every time."
  (:require [clojure.test :refer [deftest is testing]]
            [sommelier.demo :as demo])
  (:import (java.io File)))

(defn- temp-path []
  (let [f (File/createTempFile "sommelier-demo" ".db")]
    (.deleteOnExit f)
    (.getAbsolutePath f)))

(deftest the-demo-finds-what-goes-together
  (let [{:keys [summary top]} (demo/run! (temp-path))
        habits (set (map #(set (concat (:antecedent %) (:consequent %))) top))]
    (testing "every non-empty order is a basket, and rules are written"
      (is (< 900 (:baskets summary) 1001))
      (is (pos? (:rules summary))))
    (testing "the strongest rules are the habits it was made with, well above chance, each shown once"
      (is (> (:lift (first top)) 2.0))
      (is (every? #(= 2 (count %)) habits))                       ; pairs: A -> B
      (is (= (count top) (count habits)))                          ; no habit twice
      (is (contains? habits #{"nappies" "baby wipes"}))
      (is (contains? habits #{"beer" "crisps"}))
      (is (some #(contains? habits %) [#{"pasta" "pasta sauce"} #{"pasta" "parmesan"} #{"pasta sauce" "parmesan"}])))
    (testing "the same shop every time"
      (is (= (map demo/rule-line top) (map demo/rule-line (:top (demo/run! (temp-path)))))))))

(deftest a-rule-reads-as-a-sentence
  (is (= "pasta, pasta sauce -> parmesan  (lift 3.9, right 52%, in 9% of orders)"
         (demo/rule-line {:antecedent ["pasta" "pasta sauce"] :consequent ["parmesan"]
                          :confidence 0.52 :lift 3.91 :support 0.091}))))
