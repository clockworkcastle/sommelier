(defproject io.github.clockworkcastle/sommelier "2.0.0-SNAPSHOT"
  :description "Finds which items go together in your own database and writes the rules to a table."
  :url "https://github.com/clockworkcastle/sommelier"
  :license {:name "MIT" :url "https://opensource.org/licenses/MIT"}

  :dependencies [[org.clojure/clojure "1.12.0"]
                 [org.clojure/tools.cli "1.1.230"]
                 [org.clojure/data.json "2.5.0"]
                 [com.github.seancorfield/next.jdbc "1.3.955"]
                 ;; Bundled drivers. Any other JDBC driver can be added to the classpath.
                 [org.xerial/sqlite-jdbc "3.50.3.0"]
                 [org.postgresql/postgresql "42.7.4"]]

  ;; the SQLite driver loads native code: allowed, so newer Java doesn't warn (or, later, block it)
  :jvm-opts ["--enable-native-access=ALL-UNNAMED"]
  :main sommelier.main
  :source-paths ["src"]
  :test-paths ["test"]
  ;; sommelier.Sommelier is a compiled class so Java projects can call it.
  :aot [sommelier.java]

  :profiles {:uberjar {:aot :all
                       :uberjar-name "sommelier.jar"
                       ;; the same for java -jar sommelier.jar (Java 22+ reads this; older Java ignores it)
                       :manifest {"Enable-Native-Access" "ALL-UNNAMED"}}})
