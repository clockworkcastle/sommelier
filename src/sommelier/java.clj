(ns sommelier.java
  "A plain Java class, sommelier.Sommelier, so Java projects (Spring Boot
  included) can use Sommelier without knowing Clojure:

    Map<String, Object> summary = Sommelier.run(\"sommelier.edn\");
    List<Map<String, Object>> rules = Sommelier.mine(baskets, 0.01, 0.2, 3);"
  (:require [sommelier.config :as config]
            [sommelier.core :as core])
  (:gen-class
   :name sommelier.Sommelier
   :methods [^:static [run [String] java.util.Map]
             ^:static [mine [java.util.Collection double double int] java.util.List]]))

(defn- java-map
  "Keyword keys become strings, vectors stay as java.util.List."
  [m]
  (java.util.LinkedHashMap. ^java.util.Map (update-keys m name)))

(defn -run
  "Runs the job once from a config file and returns the summary."
  [path]
  (java-map (core/run! (config/load-file! path))))

(defn -mine
  "Baskets (a collection of collections of strings) in, rules out."
  [baskets min-support min-confidence max-size]
  (java.util.ArrayList.
   ^java.util.Collection
   (map java-map
        (:rules (core/mine (map #(set (map str %)) baskets)
                           {:min-support min-support
                            :min-confidence min-confidence
                            :max-size max-size})))))
