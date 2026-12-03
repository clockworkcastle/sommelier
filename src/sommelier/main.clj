(ns sommelier.main
  "The command line: `run` once, then exit (or `demo`, to try it on a made-up shop). Scheduling is left to the scheduler you already have (cron, a
  Kubernetes CronJob, Airflow, or a Spring @Scheduled method calling the library)."
  (:require [clojure.string :as str]
            [clojure.tools.cli :as cli]
            [sommelier.config :as config]
            [sommelier.core :as core]
            [sommelier.demo :as demo])
  (:import (java.time Instant))
  (:gen-class))

(def cli-options
  [["-c" "--config FILE" "Config file" :default "sommelier.edn"]
   ["-h" "--help"]])

(def usage
  (str/join \newline
            ["Sommelier: finds which items go together and writes the rules to a table."
             ""
             "Usage: java -jar sommelier.jar run [options]"
             "       java -jar sommelier.jar demo"
             ""
             "Commands:"
             "  run   Run once, then exit (schedule it with cron, a Kubernetes CronJob or Airflow)"
             "  demo  Try it: makes a shop of 1,000 orders in sommelier-demo.db and shows what goes together"
             ""
             "Options:"]))

(defn parse
  "What the command line asks for: [:run options], [:demo options], or [:exit code text] (help, a bad option or an
  unknown command)."
  [args]
  (let [{:keys [options arguments errors summary]} (cli/parse-opts args cli-options)]
    (cond
      (:help options) [:exit 0 (str usage \newline summary)]
      errors [:exit 1 (str/join \newline errors)]
      (= ["run"] arguments) [:run options]
      (= ["demo"] arguments) [:demo options]
      :else [:exit 1 (str usage \newline summary)])))

(defn- log
  [& parts]
  (println (str (Instant/now) " " (str/join " " parts))))

(defn- run-once
  [config]
  (let [{:keys [baskets itemsets rules table millis]} (core/run! config)]
    (log "Read" baskets "baskets, found" itemsets "frequent item sets, wrote"
         rules "rules to" table "in" (str millis "ms"))))

(defn -main
  [& args]
  (let [[what code-or-options text] (parse args)
        exit (fn [code text] (println text) (System/exit code))]
    (if (= :exit what)
      (exit code-or-options text)
      (try
        (if (= :demo what)
          (demo/print! "sommelier-demo.db")
          (run-once (config/load-file! (:config code-or-options))))
        (System/exit 0)
        (catch Exception e
          (exit 1 (str "Failed: " (ex-message e))))))))
