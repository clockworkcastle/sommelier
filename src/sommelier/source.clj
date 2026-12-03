(ns sommelier.source
  "Reads baskets from the user's database: either from a table mapped in
  the config, or from the user's own query returning basket and item."
  (:require [next.jdbc :as jdbc])
  (:import (java.sql Timestamp)
           (java.time Instant ZoneOffset)
           (java.time.format DateTimeFormatter)
           (java.time.temporal ChronoUnit)))

(def ^:private text-format
  (.withZone (DateTimeFormatter/ofPattern "yyyy-MM-dd HH:mm:ss") ZoneOffset/UTC))

(defn cutoff
  "The oldest moment still inside the window, in the form the date column
  compares against: a JDBC timestamp, or ISO text (for SQLite)."
  [^Instant now window-days date-type]
  (let [moment (.minus now (long window-days) ChronoUnit/DAYS)]
    (case date-type
      :timestamp (Timestamp/from moment)
      :text (.format text-format moment))))

(defn sql
  "The query and its parameters. Names were checked by sommelier.config."
  [{:keys [source window-days date-type]} now]
  (let [{:keys [table basket item date query]} source
        params (if window-days [(cutoff now window-days date-type)] [])]
    (if query
      (into [query] params)
      (into [(str "SELECT " basket " AS basket, " item " AS item FROM " table
                  (when window-days (str " WHERE " date " >= ?")))]
            params))))

(defn baskets
  "Streams the rows and groups them into baskets (sets of item strings).
  Rows with no basket or no item are skipped."
  [ds config now]
  (vals (reduce (fn [acc row]
                  (let [basket (:basket row)
                        item (:item row)]
                    (if (and (some? basket) (some? item))
                      (update acc (str basket) (fnil conj #{}) (str item))
                      acc)))
                {}
                (jdbc/plan ds (sql config now) {:fetch-size 5000}))))
