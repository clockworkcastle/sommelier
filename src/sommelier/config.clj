(ns sommelier.config
  "Reads and checks the EDN config file.

  Secrets stay out of the file: write #env \"NAME\" and the value is read
  from that environment variable."
  (:require [clojure.edn :as edn]
            [clojure.string :as str]))

(def defaults
  {:min-support 0.01
   :min-confidence 0.2
   :max-size 3
   :window-days 90
   :date-type :timestamp
   :output {:table "sommelier_rules"}})

(def ^:private identifier
  "A table or column name, optionally with a schema: orders or shop.orders."
  #"[A-Za-z_][A-Za-z0-9_]*(\.[A-Za-z_][A-Za-z0-9_]*)?")

(defn identifier?
  [s]
  (boolean (and (string? s) (re-matches identifier s))))

(defn- env
  [name]
  (or (System/getenv (str name))
      (throw (ex-info (str "Environment variable " name " is not set") {:env name}))))

(defn parse
  "Reads config text (EDN) and fills in the defaults."
  [text]
  (let [read (edn/read-string {:readers {'env env}} text)]
    (-> (merge defaults read)
        (update :output #(merge (:output defaults) %)))))

(defn problems
  "Returns a list of plain-English problems with the config, empty if fine."
  [{:keys [db source min-support min-confidence max-size window-days date-type output]}]
  (let [{:keys [table basket item date query]} source]
    (cond-> []
      (not (or (string? db) (map? db)))
      (conj ":db must be a JDBC URL string or a next.jdbc db-spec map")

      (not (map? source))
      (conj ":source is missing")

      (and (map? source) query (or table basket item))
      (conj ":source takes either :query or :table/:basket/:item, not both")

      (and (map? source) (not query) (not (and table basket item)))
      (conj ":source needs :table, :basket and :item (or a :query)")

      (some #(and % (not (identifier? %))) (when-not query [table basket item date]))
      (conj ":source names may only use letters, digits, _ and one schema dot")

      (and (map? source) (not query) window-days (not date))
      (conj ":window-days needs :source :date (or set :window-days nil)")

      (and query window-days (not= 1 (count (re-seq #"\?" query))))
      (conj "with :window-days, :query needs exactly one ? for the cut-off date")

      (not (and (number? min-support) (< 0 min-support) (<= min-support 1)))
      (conj ":min-support must be above 0 and at most 1")

      (not (and (number? min-confidence) (<= 0 min-confidence 1)))
      (conj ":min-confidence must be between 0 and 1")

      (not (and (integer? max-size) (>= max-size 2)))
      (conj ":max-size must be a whole number, 2 or more")

      (and window-days (not (and (integer? window-days) (pos? window-days))))
      (conj ":window-days must be a positive whole number")

      (not (#{:timestamp :text} date-type))
      (conj ":date-type must be :timestamp or :text")

      (not (identifier? (:table output)))
      (conj ":output :table may only use letters, digits, _ and one schema dot"))))

(defn load-file!
  "Reads, fills in and checks a config file. Throws with every problem listed."
  [path]
  (let [config (parse (slurp path))
        found (problems config)]
    (when (seq found)
      (throw (ex-info (str "Config problems in " path ":\n- " (str/join "\n- " found))
                      {:problems found})))
    config))
