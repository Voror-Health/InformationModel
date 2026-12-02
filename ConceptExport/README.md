# ConceptExport (Java 21 / MySQL 8.4)

Port of `InformationModel/ConceptExport` (2026-11-18). It is a cron job that checks the IM and reference databases for new
rows and publishes them as zipped TSV files in the `ImportData` git repository for IM2.

```
java -jar ConceptExport.jar <ImportData checkout folder>
```

On each run it does the following (unchanged):
1. `git fetch` and `git reset --hard origin/main` in the folder.
2. For each exporter: unzip the file, count its rows, and count the rows in the database. If they differ, export the whole
   table/query to the file and re-zip it as a 25 MB split archive (`zip -s 25m`).

   | Exporter | Folder | File | Database |
   |---|---|---|---|
   | NewConcept | `IMv1/` | `concepts.zip` | im-database |
   | EmisMap | `EMIS/` | `emis_codes.zip` | reference-database |
   | EmisDrug | `EMIS/` | `EMISDrugs.zip` | reference-database |
   | TPPConcept | `TPP_Vision_Maps/` | `tpp_ctv3_lookup_2.zip` | reference-database |
   | TPPMap | `TPP_Vision_Maps/` | `tpp_ctv3_to_snomed.zip` | reference-database |
3. If anything changed: `git add .`, `git commit`, `git push -u origin main`.

## Configuration

The config DB comes from the environment variables `CONFIG_JDBC_URL`, `CONFIG_JDBC_USERNAME` and `CONFIG_JDBC_PASSWORD`. They
are read by the tool's own `ConfigHelper`, not the Endeavour ConfigManager, so `CONFIG_JDBC_CLASS` is not needed.

| app_id | config_id | config_data |
|---|---|---|
| `concept-export` | `im-database` | `{"url": "jdbc:mysql://host:3306/im", "username": "...", "password": "..."}` |
| `concept-export` | `reference-database` | `{"url": "jdbc:mysql://host:3306/reference", "username": "...", "password": "..."}` |

On MySQL 8.4 (`caching_sha2_password`), either let the driver use TLS (the default) or add
`?useSSL=false&allowPublicKeyRetrieval=true` to the URLs. Both work. Only the `concept-export` app_id is read: there's no `global` fallback.

Installation is unchanged (from the original README). Put the jar in `/opt/ConceptExport/bin`, `src/main/resources/ConceptExport.sh`
(also bundled in the jar) in `/opt/ConceptExport`, and an `ImportData` clone with `git config user.name/user.email` in
`/opt/ConceptExport/ImportData`. Then add a weekly cron entry: `0 0 * * 0 root /opt/ConceptExport/ConceptExport.sh >> /opt/ConceptExport/log.txt 2>&1`.
The script reads the `CONFIG_JDBC_*` variables from `/opt/tomcat/bin/setenv.sh`, and its `java` must now be Java 21.

## What changed

| Area | Change |
|---|---|
| Build | Fresh pom (parent `../pom.xml`), Java 21. The fat jar `target/ConceptExport.jar` keeps the same Main-Class |
| Dependencies | `mysql-connector-java` 8.0.x → `com.mysql:mysql-connector-j` 8.4.0. Jackson was a mix of databind 2.13.4.2 and core/annotations 2.12.3; it is now all 2.18.1. The unused AWS SDK v2 BOM import was dropped |
| Java code | **unchanged** |

Java 21 notes: `Runtime.exec(String)` (used for `git` and `zip`) has been deprecated since Java 18 but still works. The build
shows deprecation warnings only. The SQL is plain `SELECT`/`COUNT` and streams with `setFetchSize(Integer.MIN_VALUE)`, which
Connector/J 8.4 still supports.

Needs on the PATH: **`git`**, and **`zip`** (Info-ZIP, for split archives) when there are changes. The tool was written for Linux.

Kept as in the original (not fixed): the command output is read with `InputStream.available()` after `waitFor()`, so a very
chatty command could fill the pipe and hang, and only part of the output gets logged. The commit message is literally `"ConceptExport"`,
with the quotes, because `Runtime.exec` splits on spaces and doesn't strip them.

## Tests

- `BaseExporterTest`: split-archive clean-up, and `Runtime.exec` on Java 21 (skipped if `git` isn't on the PATH).
- `ExportersMySqlTest` (opt-in, `-Dim.test.mysql.url=...`): runs every exporter's count and export SQL on MySQL 8.4 against
  test-only tables with just the selected columns (the live DDL isn't in any source). It checks the TSV output, including
  `NULL` and the `\t`/`\n` escaping.

## Verified by running the jar (2026-11-18)

On a throwaway MySQL 8.4.9 with a password user, I set up a config DB with the two rows above (one URL non-TLS with
`allowPublicKeyRetrieval=true`, one over TLS) and a local bare git repo as `origin`. `java -jar ConceptExport.jar <clone>/` did
the fetch and reset, opened both databases, unzipped and counted all five files, reported "No changes" and exited with 0.

## Not verified

- The "changes" path end to end: `zip` isn't installed on the build machine, and nothing was pushed to the real `ImportData` repo.
  The export itself is covered by `ExportersMySqlTest`.
- The real IM and reference databases (their table definitions are not available).
