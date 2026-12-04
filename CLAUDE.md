# Working on Sommelier

- Clojure, Leiningen. `lein test` must pass before every commit; add a test with every change.
- Keep `sommelier.apriori` pure (no database, no clock). Database code lives in `source` and `sink`.
- The output table's columns are a public contract: only add, never rename or remove.
- Names from the config go into SQL, so they must pass `sommelier.config/identifier?`. Values always go in as `?` parameters.
- Never commit `sommelier.edn`, `.env`, `*.db` or `*.log`. Never print connection strings or passwords.
- Commit as `freid001 <freid001@users.noreply.github.com>`. Push only when asked.
- Official or well-established dependencies only (Clojure contrib, next.jdbc, JDBC drivers).
- Docs (the README) follow the family's writing guide: https://clockworkcastle.github.io/writing-docs/.
