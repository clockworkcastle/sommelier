(ns sommelier.sink
  "Writes the rules to the output table. The old rules are replaced in one
  transaction, so readers see either the old set or the new one, never half."
  (:require [clojure.data.json :as json]
            [clojure.string :as str]
            [next.jdbc :as jdbc]
            [next.jdbc.prepare :as prepare]))

(def columns
  "The output table's columns. This is Sommelier's public contract: only
  add columns, never rename or remove them, without a major version."
  ["antecedent" "consequent" "antecedent_size" "baskets" "support"
   "confidence" "lift" "leverage" "conviction" "generated_at"])

(defn create-sql
  [table]
  (str "CREATE TABLE IF NOT EXISTS " table " ("
       "antecedent VARCHAR(2000) NOT NULL, "
       "consequent VARCHAR(2000) NOT NULL, "
       "antecedent_size INTEGER NOT NULL, "
       "baskets INTEGER NOT NULL, "
       "support DOUBLE PRECISION NOT NULL, "
       "confidence DOUBLE PRECISION NOT NULL, "
       "lift DOUBLE PRECISION NOT NULL, "
       "leverage DOUBLE PRECISION NOT NULL, "
       "conviction DOUBLE PRECISION, "
       "generated_at VARCHAR(30) NOT NULL)"))

(defn- row
  [generated-at {:keys [antecedent consequent baskets support confidence lift leverage conviction]}]
  [(json/write-str antecedent) (json/write-str consequent) (count antecedent) baskets
   support confidence lift leverage conviction generated-at])

(defn write!
  "Replaces the table's rules with `rules`. Returns how many were written."
  [ds table rules generated-at]
  (jdbc/execute! ds [(create-sql table)])
  (jdbc/with-transaction [tx ds]
    (jdbc/execute! tx [(str "DELETE FROM " table)])
    (when (seq rules)
      (with-open [ps (jdbc/prepare tx [(str "INSERT INTO " table " ("
                                            (str/join ", " columns)
                                            ") VALUES ("
                                            (str/join ", " (repeat (count columns) "?"))
                                            ")")])]
        (prepare/execute-batch! ps (map #(row generated-at %) rules)))))
  (count rules))
