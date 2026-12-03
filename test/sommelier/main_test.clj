(ns sommelier.main-test
  (:require [clojure.test :refer [deftest is testing]]
            [sommelier.main :as main]))

(deftest the-command-line-runs-once
  (testing "run, with the config file given or the default"
    (is (= [:run {:config "sommelier.edn"}] (main/parse ["run"])))
    (is (= [:run {:config "shop.edn"}] (main/parse ["run" "--config" "shop.edn"]))))
  (testing "scheduling is left to your scheduler: there's no schedule command"
    (is (= :exit (first (main/parse ["schedule"]))))
    (is (= 1 (second (main/parse ["schedule"]))))
    (is (= 1 (second (main/parse ["run" "--every" "24"])))))
  (testing "demo: the made-up shop"
    (is (= :demo (first (main/parse ["demo"])))))
  (testing "help, and nothing at all"
    (is (= 0 (second (main/parse ["--help"]))))
    (is (= 1 (second (main/parse []))))))
