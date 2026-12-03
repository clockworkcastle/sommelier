(ns sommelier.core
  "The library entry points: `mine` for baskets you already have, and
  `run!` for the whole job (read the database, mine, write the table)."
  (:refer-clojure :exclude [run!])
  (:require [next.jdbc :as jdbc]
            [sommelier.apriori :as apriori]
            [sommelier.config :as config]
            [sommelier.sink :as sink]
            [sommelier.source :as source])
  (:import (java.time Instant)))

(defn mine
  "Rules from baskets in memory. `options` takes :min-support,
  :min-confidence and :max-size; missing ones use the defaults."
  ([baskets] (mine baskets {}))
  ([baskets options]
   (apriori/mine baskets (merge (select-keys config/defaults [:min-support :min-confidence :max-size])
                                options))))

(defn run!
  "Runs the job once with a checked config map. `now` is only passed in by
  tests. Returns a summary map."
  ([config] (run! config (Instant/now)))
  ([config ^Instant now]
   (let [started (System/nanoTime)
         ds (jdbc/get-datasource (:db config))
         baskets (source/baskets ds config now)
         found (apriori/mine baskets config)
         table (get-in config [:output :table])
         written (sink/write! ds table (:rules found) (str now))]
     {:baskets (:baskets found)
      :itemsets (count (:itemsets found))
      :rules written
      :table table
      :millis (quot (- (System/nanoTime) started) 1000000)})))
