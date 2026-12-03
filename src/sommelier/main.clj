(ns sommelier.main
  "The command line: `run` once, or `schedule` to keep running."
  (:require [clojure.string :as str]
            [clojure.tools.cli :as cli]
            [sommelier.config :as config]
            [sommelier.core :as core])
  (:import (java.time Instant)
           (java.util.concurrent Executors TimeUnit))
  (:gen-class))

(def cli-options
  [["-c" "--config FILE" "Config file" :default "sommelier.edn"]
   ["-e" "--every HOURS" "Hours between runs (schedule only)"
    :default 24
    :parse-fn parse-long
    :validate [#(and % (pos? %)) "must be a positive whole number"]]
   ["-h" "--help"]])

(def usage
  (str/join \newline
            ["Sommelier: finds which items go together and writes the rules to a table."
             ""
             "Usage: java -jar sommelier.jar <command> [options]"
             ""
             "Commands:"
             "  run       Run once, then exit (use this from cron, Kubernetes or Airflow)"
             "  schedule  Run now, then again every --every hours"
             ""
             "Options:"]))

(defn- log
  [& parts]
  (println (str (Instant/now) " " (str/join " " parts))))

(defn- run-once
  [config]
  (let [{:keys [baskets itemsets rules table millis]} (core/run! config)]
    (log "Read" baskets "baskets, found" itemsets "frequent item sets, wrote"
         rules "rules to" table "in" (str millis "ms"))))

(defn- schedule
  [config hours]
  (log "Running now, then every" hours "hours")
  (doto (Executors/newSingleThreadScheduledExecutor)
    (.scheduleWithFixedDelay
     (fn []
       (try (run-once config)
            (catch Exception e
              (log "Run failed, will try again next time:" (ex-message e)))))
     0 (long hours) TimeUnit/HOURS))
  @(promise))

(defn -main
  [& args]
  (let [{:keys [options arguments errors summary]} (cli/parse-opts args cli-options)
        command (first arguments)
        exit (fn [code text] (println text) (System/exit code))]
    (cond
      (:help options) (exit 0 (str usage \newline summary))
      errors (exit 1 (str/join \newline errors))
      (not (#{"run" "schedule"} command)) (exit 1 (str usage \newline summary)))
    (try
      (let [config (config/load-file! (:config options))]
        (if (= "run" command)
          (do (run-once config) (System/exit 0))
          (schedule config (:every options))))
      (catch Exception e
        (exit 1 (str "Failed: " (ex-message e)))))))
