<h1><img src="docs/logo.svg" alt="Sommelier" height="96"></h1>

*Knows what goes with what.* Part of [Clockwork Castle](https://github.com/clockworkcastle).

**Finds which items go together in your own database, and writes the rules to a table.**

A sommelier tells you what goes with what. Point Sommelier at your sales (or any other "baskets" of things), map a few columns, and it writes a table of "people who buy X also buy Y" rules that your app can read with plain SQL. No data scientist, no notebook, no service to call, and your data never leaves your database.

> **Status:** v2, a rewrite in progress. v1 (2017–21) was a hosted service; see [History](#history).

## Contents
- [How It Works](#how-it-works)
- [Why It Exists](#why-it-exists)
- [Quick Start](#quick-start)
- [Configuration](#configuration)
- [Scheduling](#scheduling)
- [The Output Table](#the-output-table)
- [What The Numbers Mean](#what-the-numbers-mean)
- [Using it as a library (Clojure or Java)](#using-it-as-a-library)
- [Use Cases](#use-cases)
- [Design Decisions](#design-decisions)
- [Roadmap](#roadmap)
- [History](#history)
- [Developing](#developing)

## How It Works

```
your database ──► read baskets ──► Apriori ──► rules table ──► your app reads it with SQL
   (orders)      (mapped table     (frequent     (replaced in
                  or your query,    item sets     one transaction)
                  last N days)      → rules)
```

1. **Read:** Sommelier reads `basket, item` pairs from your database: either from a table you map in the config, or from your own SQL query. Only the last `window-days` days are read (a rolling window), so it stays fast and the rules follow what is selling now.
2. **Mine:** the [Apriori algorithm](https://en.wikipedia.org/wiki/Apriori_algorithm) finds the item sets that appear in enough baskets, then turns them into rules with support, confidence, lift, leverage and conviction.
3. **Write:** the rules replace the contents of an output table in one transaction, so your app sees either the old rules or the new ones, never half.
4. **Repeat:** run it once a day from cron, a Kubernetes CronJob or Airflow: scheduling is up to you.

The algorithm itself is well known. What Sommelier adds is everything around it: mapping to *your* schema, the rolling window, publishing safely to a table, and the measures done correctly, all out of the box.

## Why It Exists

Market basket analysis usually means a data scientist exporting data, running a notebook (Python's mlxtend, or Spark's FP-Growth) and building a pipeline around it. Shops with a developer but no data team rarely get that far.

The closest ready-made tool was the association rules function in [Apache MADlib](https://madlib.apache.org/), a Postgres extension. MADlib has since retired, and extensions like it can't be installed on most managed databases (AWS RDS, Google Cloud SQL, Azure, Supabase) anyway. Sommelier runs *outside* the database and connects with an ordinary JDBC user, so it works anywhere you can connect to.

## Quick Start

You need Java 21+ (and [Leiningen](https://leiningen.org/) to build from source).

**Try it first** on a made-up shop: 1,000 orders where some items clearly go together. It needs no database of your
own and prints the strongest rules (the database it makes, `sommelier-demo.db`, is yours to open and explore):

```bash
lein uberjar                                  # builds target/sommelier.jar
java -jar target/sommelier.jar demo           # nappies -> baby wipes  (lift 8.8, right 77%, in 6% of orders)...
```

Then on your own database:

```bash
cp sommelier.example.edn sommelier.edn        # then edit it
export SOMMELIER_DB_URL='jdbc:postgresql://localhost:5432/shop?user=reader&password=...'
java -jar target/sommelier.jar run            # run once
```

Then, in your app:

```sql
SELECT consequent, confidence, lift
FROM sommelier_rules
WHERE antecedent = '["beer"]'
ORDER BY lift DESC
LIMIT 5;
```

## Configuration

The config is an [EDN](https://github.com/edn-format/edn) file (`sommelier.edn` by default, `--config` to change). Write `#env "NAME"` to read a value from an environment variable, so passwords stay out of the file. See [`sommelier.example.edn`](sommelier.example.edn) for every option.

**Simple: map your columns**

```clojure
{:db #env "SOMMELIER_DB_URL"
 :source {:table "order_lines" :basket "order_id" :item "sku" :date "ordered_at"}}
```

**Advanced: your own query** (for joins and filters). Return columns named `basket` and `item`, with one `?` for the window's cut-off date:

```clojure
{:db #env "SOMMELIER_DB_URL"
 :source {:query "SELECT o.id AS basket, l.sku AS item
                  FROM orders o JOIN order_lines l ON l.order_id = o.id
                  WHERE o.status = 'complete' AND o.created_at >= ?"}}
```

| Option | Default | Meaning |
|---|---|---|
| `:window-days` | `90` | Only read baskets from the last N days. `nil` reads everything. |
| `:date-type` | `:timestamp` | How the cut-off is compared: a JDBC timestamp, or `:text` (ISO dates stored as text, common in SQLite). |
| `:min-support` | `0.01` | An item set must appear in at least this share of baskets. |
| `:min-confidence` | `0.2` | A rule must be right at least this share of the time. |
| `:max-size` | `3` | Largest item set; 3 allows rules like `{a b} → {c}`. |
| `:output :table` | `sommelier_rules` | Where the rules go. Created if missing. |

**Databases:** SQLite and PostgreSQL drivers are bundled. For others (MySQL, SQL Server, Oracle…) put their JDBC driver on the classpath:

```bash
java -cp sommelier.jar:mysql-connector-j.jar sommelier.main run
```

**Safety:** table and column names are checked (letters, digits, `_`, one schema dot) before they go into SQL. Use a **read-only user** and, for big shops, point Sommelier at a **read replica** so the batch never slows the live site. It needs write access only to its output table.

## Scheduling

Sommelier is built to be run by the scheduler you already have:

```bash
# cron: every night at 03:00
0 3 * * *  java -jar /opt/sommelier/sommelier.jar run --config /etc/sommelier.edn
```

```yaml
# Kubernetes CronJob (the container image is on the roadmap)
schedule: "0 3 * * *"
command: ["java", "-jar", "/app/sommelier.jar", "run"]
```

Airflow: call the same command from a `BashOperator`, or from a `KubernetesPodOperator` once the image exists.

Sommelier has no scheduler of its own on purpose: yours already knows about retries, alerts and time zones. In a
Java or Clojure app, call the library from your own scheduled job instead (see below).

## The Output Table

This table is Sommelier's public contract: columns are only ever added, never renamed or removed, without a major version.

| Column | Type | Meaning |
|---|---|---|
| `antecedent` | text (JSON array) | The "if" side, sorted: `["beer","chips"]` |
| `consequent` | text (JSON array) | The "then" side: `["nuts"]` |
| `antecedent_size` | integer | Items on the "if" side |
| `baskets` | integer | Baskets containing both sides |
| `support` | double | Share of baskets containing both sides |
| `confidence` | double | Of baskets with the antecedent, the share that also had the consequent |
| `lift` | double | How much more likely than chance (1 = no link) |
| `leverage` | double | Support minus what chance alone would give |
| `conviction` | double, nullable | How rarely the rule is wrong compared with chance; `NULL` when confidence is 1 |
| `generated_at` | text | When this run happened (ISO-8601, UTC) |

## What The Numbers Mean

With 5 baskets, `{beer chips nuts}`, `{beer chips}`, `{beer nuts}`, `{chips}`, `{beer chips nuts}`:

| Rule | Support | Confidence | Lift | Reading |
|---|---|---|---|---|
| beer → nuts | 0.6 | 0.75 | 1.25 | Beer buyers are 25% more likely than average to buy nuts |
| chips → nuts | 0.4 | 0.5 | 0.83 | Chips buyers are *less* likely to buy nuts: not a good recommendation |

**Lift above 1** is what you want for recommendations. Confidence alone can mislead: a rule pointing at a very popular item has high confidence even when there is no real link.

## Using It As A Library

Most people will use the CLI, but the core is a library.

**Clojure:**

```clojure
(require '[sommelier.core :as sommelier])

(sommelier/mine [#{"beer" "chips"} #{"beer" "nuts"} #{"beer" "chips" "nuts"}]
                {:min-support 0.3 :min-confidence 0.5})
;; => {:baskets 3, :itemsets {...}, :rules [{:antecedent [...], :consequent [...], :lift ..., ...}]}

(sommelier/run! (sommelier.config/load-file! "sommelier.edn"))   ; the whole job
```

**Java (Spring Boot included):** Clojure compiles to normal JVM classes, so Java can call Sommelier like any other jar through the `sommelier.Sommelier` class:

```java
import sommelier.Sommelier;

Map<String, Object> summary = Sommelier.run("sommelier.edn");

List<Map<String, Object>> rules = Sommelier.mine(
    List.of(List.of("beer", "chips"), List.of("beer", "nuts")),
    0.3, 0.5, 3);   // min support, min confidence, max size
```

In a Spring app you could call `Sommelier.run(...)` from a `@Scheduled` method instead of running the CLI.

## Use Cases

Anything with "baskets":

- **Shops:** frequently bought together (the classic). Best fit: shops with a developer but no data scientist, on their own database (WooCommerce, Magento, custom builds).
- **Content sites:** articles read in the same visit.
- **SaaS:** "teams that use feature X also use Y".
- **Recipes:** ingredients that go together.
- **Support:** ticket tags that come up together.

These are item-to-item recommendations: they need no user profiles, which keeps them simple and privacy-friendly.

## Design Decisions

- **A tool, not a service.** Sommelier runs on *your* data, on *your* schedule, and writes to *your* database, in the same family as Flyway or dbt. The interface is "SQL in, table out" rather than an HTTP API.
- **Outside the database, not an extension.** Works on managed databases and on any database with a JDBC driver.
- **A rolling window, not all history.** Keeps runs fast and storage bounded, and the rules follow current trends.
- **Apriori first.** Easy to understand and explain, and fast enough for a 30–90 day window. FP-Growth (same rules, faster) can be added behind the same function later.
- **One language.** Clojure throughout: the job is mostly transforming data (baskets → counts → rules), which Clojure is good at.
- **Support done right.** A rule's support is the share of baskets containing *both* sides together. v1 used `min(support(A), support(C))`, which overstated every measure for weakly linked items.

## Roadmap

Ideas, roughly in order:

- [ ] Container image (for Kubernetes CronJobs and Airflow) on GitHub Container Registry
- [ ] Releases: the jar on GitHub Releases; the library on [Clojars](https://clojars.org/) as `io.github.clockworkcastle/sommelier`
- [ ] Incremental item-pair counts, so simple pair rules can update without a full run
- [ ] FP-Growth as an alternative to Apriori for bigger data
- [ ] `sommelier check`: test the config and connection, and show a preview of the rules
- [ ] Export rules to Neo4j as `(item)-[:GOES_WITH {lift}]->(item)` for graph queries
- [ ] A small admin page (projects, thresholds, top rules)
- [ ] Optional push API for shops without database access (e.g. hosted platforms)
- [ ] A GraalVM native binary: one file, no Java needed
- [ ] Announce: Show HN, r/Clojure, r/PostgreSQL, Clojurians Slack, Clojure Deref

## History

**v1 (2017–21)** was "market basket analysis as a service": a Clojure API with Auth0 sign-in, MongoDB storage, an SQS job queue, a scheduled task runner and Terraform for AWS. Clients pushed baskets to the API and fetched rules back. v2 replaced it in this repository; v1 is no longer published.

**v2 (2026)** is a clean rewrite as a small tool that runs on your own database. No accounts, queue, MongoDB or cloud infrastructure: one jar, one config file, one output table.

## Developing

```bash
lein test        # unit tests + end-to-end tests against a temporary SQLite file
lein uberjar     # target/sommelier.jar
lein run -- run --config sommelier.edn
```

| Namespace | Job |
|---|---|
| `sommelier.apriori` | The algorithm: pure functions, baskets in, rules out |
| `sommelier.config` | Reads and checks the EDN config |
| `sommelier.source` | Reads baskets from the database |
| `sommelier.sink` | Writes the rules table |
| `sommelier.core` | Library entry points: `mine` and `run!` |
| `sommelier.main` | The command line |
| `sommelier.java` | The `sommelier.Sommelier` class for Java callers |

## License

[MIT](LICENSE)
