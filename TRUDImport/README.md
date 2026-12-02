# TRUDImport (Java 21 / MySQL 8.4)

Port of `InformationModel/TRUDImport` (2026-11-18). It reads a SNOMED CT RF2 release (International + UK Clinical + UK Drug)
and patches a copy of the live IM database. It adds new concepts and "is a" relationships, then writes the patch tables to
the `im_patch` schema and the transitive closure to `im_patch.concept_tct_meta`. `src/main/database/patch_live.sql` then
applies the patch to the live IM. See the original procedure below.

```
java -jar TRUDImport.jar <RF2 folder> "<jdbc connection string>" [secure]
```

No config DB: the JDBC URL argument carries the user and password, e.g.
`jdbc:mysql://host:3306/im?user=...&password=...&allowLoadLocalInfile=true`.

## What changed

| Area | Change |
|---|---|
| Build | Fresh pom (parent `../pom.xml`), Java 21. The original built only a thin jar with no main class in the manifest, so the driver had to be put on the classpath by hand. It now builds a **runnable fat jar** `target/TRUDImport.jar` (Main-Class `org.endeavourhealth.informationmodel.TRUDImport`) |
| Driver | `mysql-connector-java` 8.0.x (BOM) → `com.mysql:mysql-connector-j` 8.4.0 |
| Java code | **unchanged** |
| `patch_live.sql` | `SELECT @isa := dbid ...` → `SELECT dbid INTO @isa ...` (assigning user variables inside expressions is deprecated in 8.x) |
| `import_tct.sql` | unchanged. It's a manual helper with a hard-coded 5.7 path, and the importer now loads the closure itself. It still runs on 8.4 with deprecation warnings (`utf8`, `int(11)`) |

Kept on purpose: the `CHARSET=utf8` (utf8mb3) of `im_patch.concept_tct_meta`. utf8mb3 is deprecated, but 8.4 still
accepts it, and a utf8mb3 column joins cleanly with a utf8mb4 `concept.id` of any collation. A utf8mb4 default-collation column
can fail with "Illegal mix of collations" against a `utf8mb4_bin` `concept.id`, and the live collation isn't known here.

## Running on MySQL 8.4

- **`secure` mode** runs `SET GLOBAL local_infile=1` (needs `SYSTEM_VARIABLES_ADMIN`) and `LOAD DATA LOCAL INFILE`.
  Connector/J 8+ refuses LOCAL INFILE unless the URL has **`allowLoadLocalInfile=true`**. That was already true with the
  original 8.0 driver.
- **Without `secure`** it runs a server-side `LOAD DATA INFILE`. The folder must then be readable by the server **and** inside
  `secure_file_priv`.
- It runs `CREATE SCHEMA im_patch`, so the account needs CREATE, and `im_patch` must not exist yet. Drop it between runs.
- The RF2 file patterns use `\` as the separator (unchanged), so the tool **only finds the files on Windows**.
- It selects on `concept.updated` and `concept_property_object.updated` (`>= start of run`). Those columns must exist with
  `ON UPDATE CURRENT_TIMESTAMP`. Client and server must agree on the time zone: Connector/J 8.4 sends the JVM's local time.
- It holds the whole release in memory. Give it a large `-Xmx`, as before.

## Original procedure (from the original README)

1. Extract the FULL UK Clinical and UK Drug RF2 releases to one folder. Take a backup of `concept`,
   `concept_property_object` and `document` from the live IM.
2. Run TRUDImport with the folder and a JDBC URL for the restored backup.
3. Back up `im_patch.concept_new`, `cpo_delete`, `cpo_new` and `concept_tct_meta`, then restore them on the live server as `im_patch`.
4. Run `patch_live.sql` in the live IM database. It inserts new concepts, deletes and adds relationships, and rebuilds
   `concept_tct`, keeping the old one as `concept_tct_old`.

## Tests

`ImporterMySqlTest` (opt-in, `-Dim.test.mysql.url=...`, Windows only) builds a tiny RF2 release with three concepts, plus a
new one and a moved relationship, in a temp folder. It runs the importer in `secure` mode against MySQL 8.4 and then runs
`patch_live.sql`. It asserts concept_new, cpo_delete, cpo_new, the closure loaded by LOAD DATA LOCAL and the rebuilt concept_tct.
The IM tables are test-only, because the live DDL isn't in any source (see the api module's reconstructed schema, `../api/src/test/resources/mysql/im-schema-reconstructed.sql`).

It also pins two behaviours of the original, which are **kept, not fixed**:
- Relationships are saved before new concepts are inserted, so a **new concept's own "is a" rows are not written** (and it gets no closure).
- `loadCPOData` LEFT JOINs `cpo_delete` without filtering on it, so **deprecated relationships stay in the closure**.
- (Also: `importConcepts` parses the RF2 `active` flag with `Boolean.parseBoolean("1")`, which is always false. The value is never used.)

## Not verified

- A real RF2 release, or a run against a real (copy of the) live IM. Only the tiny fixture and a reconstructed schema were used.
- Non-`secure` mode (server-side LOAD DATA / `secure_file_priv`).
- Running on Linux. It can't find the files there; see above.
