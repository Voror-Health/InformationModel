# api: the Information Model API (vhp-information-model.war)

This is the `api` module of [vhp-information-model](../README.md). Paths below are relative to this folder.

The Endeavour **Information Model API** (`InformationModel` modules `api` + `common`) on **Java 21 / Tomcat 11
(Jakarta EE) / Casdoor / MySQL 8.4**. It is a port, not a rewrite: same packages (`org.endeavourhealth.im.*`), same
endpoints, paths, request/response bodies and `app_id` (`information-model`), and the same DAL SQL apart from the one
MySQL 8.4 change below.

Source: `D:\OpenCode\Voror-VHP\src\InformationModel-master` (identical to `endeavour\InformationModel`). The early port in
`D:\OpenCode\Voror-VHP\new\src\vhp-information-model` was used only as a reference (it moved to `org.voror` parents and
`voror-common`, which the ground rules rule out).

| Folder | From |
|---|---|
| `src/main/java/org/endeavourhealth/im/{dal,logic,cache}` | original `common` module, unchanged except `ConnectionPool` and `CommonJDBCDAL.search` (below) |
| `src/main/java/org/endeavourhealth/im/api/{endpoints,protectedendpoints,publicendpoints}` | original `api` module, `javax.ws.rs` imports → `jakarta.ws.rs`, nothing else |
| `src/main/java/org/endeavourhealth/im/api/framework` | new: jakarta copies of the common/api pieces the original used, plus `PathRoleFilter` |
| `src/test/java/.../logic/MappingLogicTest` | original JUnit 4 test, unchanged (runs on the JUnit vintage engine) |
| wire models (`org.endeavourhealth.im.models.*`) | the `models` module of this build (`../models`, the original sources unchanged; until 2026-11-26 the `im models` 1.25 library from `endeavour\InformationModel\models`) |

The WAR is `api/target/vhp-information-model.war`, so the context path is **`/vhp-information-model`**. The original built
`api.war` and CodeDeploy (`appspec.yml`) unpacked it as `webapps/information-model`, so callers used `/information-model`.

## What changed

| Area | Original | Port |
|---|---|---|
| Servlet API / JAX-RS | javax, Jersey 2.25 | Jakarta EE 10/11, Jersey 3.1.10 |
| Authentication | Keycloak valve + `login-config KEYCLOAK` + `keycloak.config.resolver` | `CasdoorAuthenticatorValve` (`META-INF/context.xml`), `protected_paths` = `/api/,/management/,/client/` |
| Roles per servlet | `<security-constraint>` per servlet, enforced by Keycloak | `PathRoleFilter`, mapped once per servlet in web.xml (the valve only role-checks `/api/`, with one list for the whole webapp) |
| `CustomRolesAllowedFeature` (common/security) | Keycloak | Jersey `RolesAllowedDynamicFeature` |
| `StartupConfig`, `ContextShutdownHook`, `CORSFilter`, `MappedException`, `AbstractEndpoint` (common/api) | library jar | jakarta copies in `org.endeavourhealth.im.api.framework` (same behaviour; `StartupConfig` no longer shuts down common core's `ConnectionManager`/user-manager `CacheManager`, which the IM never used) |
| common/api endpoints on `/api` | `org.endeavourhealth.coreui.endpoints` | `cache/list`, `cache/clear`, `config/api`, `config/appMenu` ported (`framework/endpoints`). **Not ported:** `security/*`, `audit/*`, `userManager/*` (Keycloak token / user-manager DB) and `/public/wellknown/*` (Keycloak front-end config). The IM has no front end in this repo |
| Swagger listing (`io.swagger.jaxrs.listing`) | `/api/swagger.json` | dropped (javax only; no IM endpoint has Swagger annotations) |
| `MultiPartFeature` | registered | dropped (no endpoint takes multipart) |
| `/public` exception mapper | named `org.endeavourhealth.ui.framework.exceptions.BaseExceptionMapper`, which doesn't exist (Jersey ignored it) | the IM's own `BaseExceptionMapper` |
| `CommonJDBCDAL.search` total | `SQL_CALC_FOUND_ROWS` + `SELECT FOUND_ROWS()` on a **second** pooled connection | `SELECT COUNT(*)` with the same FROM/WHERE on the same connection. `FOUND_ROWS()` is per session, so the old count could belong to another request; both are deprecated since MySQL 8.0.17 |
| `ConnectionPool` | builds from the `database` config row | same, plus a package-private constructor taking the row and a test hook (`setInstanceForTests`) |
| JDBC driver | MySQL (via common/api: + PostgreSQL) | MySQL only: `com.mysql:mysql-connector-j` 8.4.0 (managed by the parent, as for the tools; until 2026-11-26 `mysql-connector-java` 8.0.19 from the BOM). Checked against MySQL 8.4.9 with both |

## Endpoints and roles

The old Keycloak client roles become Casdoor roles (the `vhp_*` naming of the other ports):

| Servlet | Keycloak role (original) | Casdoor role | Endpoints |
|---|---|---|---|
| `/public/*` | none | none | `GET DbidMap?start=&end=&draftOnly=` (TSV) |
| `/api/*` | `information-model:api` | **`vhp_im_api`** | `GET Common/CodeScheme`, `GET Common/Concept/Search`, `GET Common/Concept/{id}/Related[/Reverse]`, `POST Common/RebuildTCT/{relationship}`, `GET cache/list`, `DELETE cache/clear`, `GET config/api`, `GET config/appMenu` |
| `/management/*` | `information-model:management` | **`vhp_im_management`** | `GET status`, `GET documents`, `POST documents` (deflated JSON), `GET documents/{path}/drafts` (deflated JSON) |
| `/client/*` | `information-model:client` | **`vhp_im_client`** | `GET Concept/Id`, `Concept/Core/Code`, `Term/Code`, `Concept`, `Concept/Core`, `Concept/Code`, `Term`, `Term/Core`, `ValueSet`, `POST Mapping` (the `IMClient` API) |

- No token on `/api/*`, `/management/*` or `/client/*`: **401** (valve). A valid token without the servlet's role: **403**
  (`PathRoleFilter`; on `/api/*` the valve's `required_roles` = `vhp_im_api` answers first).
- The role lists are init-params of the `ApiRoles` / `ManagementRoles` / `ClientRoles` filters in web.xml; a user needs any
  one of the listed roles, so a role can be added there without a code change.
- `PathRoleFilter` also answers 401 when there is no user at all. Valve builds from before 2026-11-16 ignore the
  webapp's `protected_paths` (AGENTS.md §6) and would let `/client/*` and `/management/*` through unauthenticated; the
  filter closes that gap. With such a valve, `app_id`/`required_roles` are also ignored (it uses `vhp-api` and the
  default roles), so deploy the fixed valve.

### Callers: transforms' `IMClient` (vhp-queuereader)

The queue reader runs the ported `IMClient` (the sibling module `../client`, java.net.http + Casdoor, same public API,
see [../client/README.md](../client/README.md)) since 2026-11-26. It calls `/client/*` with the queue reader's own
**Casdoor service token** (the service user in its `datasteward` row), so:

1. Give that Casdoor service user the **`vhp_im_client`** role.
2. The caller's `api` config row (the IM base URL read by `IMClient`) must point at
   `https://<host>/vhp-information-model`.
3. The `information-model` / `api-internal` row is no longer read by the queue reader. Another caller of the ported
   client that doesn't pass its own token needs the Casdoor fields there (client README).

`IMClientTomcat11Test` and `IMClientMySql84IntegrationTest` run the ported client against this webapp. The JDK 8 library
copy (javax JAX-RS + Keycloak) is still bundled by vhp-messaging-api and vhp-dds-ui, where it is unused.

## Configuration (config DB, `app_id` = `information-model`, `global` as fallback)

| config_id | Used by | Content |
|---|---|---|
| `database` | `ConnectionPool` (Hikari) | `{"url": "jdbc:mysql://host:3306/information-model?...", "username": "...", "password": "...", "class"?: "com.mysql.cj.jdbc.Driver", "max"?: 10, "min"?: 2, "timeoutms"?: 120000}` |
| `auth` | Casdoor valve | `casdoor-endpoint`, `org-name`, `app-name`, `client-id`, `client-secret` (as for the other apps) |
| `cors` | `CORSFilter` (optional) | `{"Access-Control-Allow-Origin": "https://a,https://b", "<header>": "<value>", ...}` |
| `appMenu`, `api` | `config/appMenu`, `config/api?api=<app>` (optional) | as before |
| `logback`, `metrics` | ConfigManager / MetricsHelper (optional) | as before |

Deployment environment as for the other apps: `CONFIG_JDBC_URL`, `CONFIG_JDBC_USERNAME`, `CONFIG_JDBC_PASSWORD` and
**`CONFIG_JDBC_CLASS=com.mysql.cj.jdbc.Driver`** (ConfigManager defaults to PostgreSQL).

### MySQL 8.4 notes

- **Don't use a bare `useSSL=false`** in the `database` URL (the original `database/00.config.sql` did). MySQL 8.4 users
  default to `caching_sha2_password`. Without TLS the driver must fetch the server's RSA key, so after every server
  restart the first login fails with *"Public Key Retrieval is not allowed"*, and keeps failing until someone logs in
  over TLS and the password is cached. Checked on 8.4.9 with the old driver 8.0.19; it is the server's authentication, so Connector/J 8.4 needs the same. Either leave TLS on (drop
  `useSSL=false`) or add `allowPublicKeyRetrieval=true` on a trusted network.
- The DAL runs under 8.4's default strict `sql_mode` (incl. `ONLY_FULL_GROUP_BY`). `getDocuments` groups by `d.dbid` and
  selects `d.path`/`d.version`, which needs `document.dbid` to be the primary key, as it is in the test schema.
- `map_value_node.function`: the DAL only uses it qualified (`v.function`), which 8.4 accepts. **Unquoted, it is
  rejected in a `CREATE TABLE` on 8.4**, so `database/03.tables.sql` doesn't run there. In any case that file is an
  older JSON-based design the DAL no longer matches.
- **The live IM schema isn't in any source we have.** The tests use `src/test/resources/mysql/im-schema-reconstructed.sql`,
  rebuilt from the DAL's SQL and the INSERTs in `database/*.sql`. Compare it with the real database before going live.

## Behaviour kept from the original on purpose (and pinned by tests)

These looked wrong, but changing them would change what callers see, so they are unchanged:

- A not-found result is `Response.ok().entity(null)`: **200 with an empty body** (IMClient reads `""` as null).
- Errors on the `text/plain` endpoints (`/client/*`, `/management/*`) are a **bare 500**, even where the mapped status
  was 404 (e.g. `?dbid=abc`). `BaseExceptionMapper` attaches a JSON `ServerException`, which Jersey can't write as
  text/plain. JSON endpoints return `{"message":"Server error <uuid>"}`. One difference from Java 8: Java 21's helpful
  NullPointerException messages are non-null, so an NPE on a JSON endpoint now also gets that body rather than none.
- `GET /api/Common/Concept/{id}/Related[/Reverse]` without `?relationship=` returns `[]`: JAX-RS injects the absent
  list as empty (not null), and the DAL then filters everything out.
- `POST /api/Common/RebuildTCT/{rel}` without `?force=` fails (500, NPE unboxing a null `Boolean`).

The one bug that *was* fixed is the term map import, below.

## Term map import (fixed 2026-11-18; may be removed later)

### What was wrong

`POST /management/documents` imports a document JSON. Its optional `TermMaps` array
(`[{"term": ..., "type": <term type concept id>, "target": <concept id>}]`) is written to `concept_term_map` by
`IMManagementJDBCDAL.importTermMaps`:

```java
String sql = "REPLACE INTO concept_term_map (term, type, target)\n" +
    "SELECT ?, typ.dbid, tgt.dbid\n" +
    "FROM concept typ\n" +
    "JOIN concept tgt\n ON tgt.id = ?\n" +     // placeholder 2 = target
    "WHERE typ.id = ?\n";                        // placeholder 3 = type
```

The original bound `target` to placeholder 3 and `type` to placeholder 2, so **every imported map was stored the wrong
way round** (type = the target concept, target = the term type). The export side (`addTermMaps`, used by
`GET /management/documents/{path}/drafts` for document dbid 0) writes the fields the right way round, so an
export-then-import round trip reversed them. Nothing in the original repo writes `TermMaps` pre-swapped.

Effects of a reversed row: `IMClient` lookups by type and term (`/client/Term`, `/client/Term/Code`) miss it; with
`autoCreate=true` they then create a new draft concept and map, so duplicates accumulate. The table's key is
`(term, type)`, so the reversed row never overwrote the real one: it is an extra row.

### The fix

The two indexes are swapped back (`stmt.setString(2, target)`, `stmt.setString(3, type)`), marked with a
`VHP port fix` comment. The SQL is unchanged. `MySql84IntegrationTest.importDocument` checks the stored direction and
that `/client/Term` finds the imported map. `termMapExportImportRoundTripKeepsDirection` exports, wipes, re-imports
and compares.

**Behaviour change for callers:** anyone who posted documents with `TermMaps` and *relied* on the reversed storage
would now get the right direction. Nothing in our code does that.

### Existing data

If documents with `TermMaps` were ever imported into the live database, it may hold reversed rows. A reversed row's
`target` is a term type concept, i.e. one that other maps use as their `type`. To list candidates, run:

```sql
SELECT m.term, typ.id AS stored_type, tgt.id AS stored_target, m.draft, m.updated
FROM concept_term_map m
JOIN concept typ ON typ.dbid = m.type
JOIN concept tgt ON tgt.dbid = m.target
WHERE m.target IN (SELECT DISTINCT type FROM concept_term_map);
```

It's a heuristic that over-reports. A reversed row puts a clinical concept in `type`, so correct maps that point at
that concept get listed too. In a test on 8.4, a reversed `('reversed demo', SN_22298006, CM_TermType1)` also listed
the correct `('heart attack', CM_TermType1, SN_22298006)`. Tell them apart by `stored_type`: in a reversed row it's a
clinical concept (e.g. `SN_…`) where a term type is expected. If *all* maps of a term type were imported reversed, that
type never appears as a `type`, and the query misses them; scanning `stored_type` for clinical concepts finds those.

Review the result by hand before changing anything. To correct a row, delete it and insert `(term, type = old target,
target = old type)` if that key doesn't exist already. The fix does not touch existing data.

### Removing term map import later

Everything is in this app; no Endeavour library is involved. To stop `POST /management/documents` importing term maps:

1. `IMManagementJDBCDAL.importDocument`: remove the `importTermMaps(root, conn);` call, and delete `importTermMaps`.
2. Decide what a document that still has a `TermMaps` array gets: either **reject it** (throw
   `IllegalArgumentException("TermMaps import is no longer supported")` before anything is written, so the caller gets a
   500 and no half-imported document; recommended), or **ignore it** silently (log a warning).
3. The export side is separate. `GET /management/documents/{path}/drafts` for document dbid 0 still exports draft term
   maps (`getDocumentDrafts` → `addTermMaps`). Keep it if someone still reads it, or remove the `dbid == 0` branch and
   `addTermMaps` too (the endpoint then returns `{"Document": ..., "Concepts": []}` for dbid 0).
4. Term maps are still created at run time by `/client/Term?autoCreate=true` and `/client/Term/Code?autoCreate=true`
   (`IMClientJDBCDAL.createTypeTermConcept` / `createTermTypeConceptAndMap`) and read by `/client/Term*`. **Removing the
   import doesn't affect those.** The transforms' `IMClient` uses them, so leave them alone.
5. Tests: in `MySql84IntegrationTest`, delete `termMapExportImportRoundTripKeepsDirection` (or only its import half), and
   change `importDocument` to drop `TermMaps` from the posted document (or to expect the rejection from step 2). Remove
   the `concept_term_map` checks there. Then run `mvn test` with `-Dim.test.mysql.url=...` (see Build and test).
6. Update this section and the endpoint table above.

To remove **all** of `POST /management/documents` instead: delete `ManagementEndpoint.importDocument` and
`IMManagementJDBCDAL.importDocument` and its private helpers (`importConcepts`, `importTermMaps`,
`getOrCreateDocumentDBId`, `getOrCreateConceptDbids`, `updateConceptDefinitions`, `updateDocumentVersion`,
`insertConceptProperty*`, `getConceptDbid`, the `idMap` field). Keep `getStatus`; its `status` would then always be
`Running`. A `POST` to the path then answers 405. Delete `MySql84IntegrationTest.importDocument` and the round-trip
test. Check first who calls it: there is no caller in the IM repo (it was fed by external IM tooling).

## Build and test

```bash
export JAVA_HOME="/c/Program Files/Java/jdk-21.0.10"; export PATH="$JAVA_HOME/bin:$PATH"
mvn -B package -pl api -am         # from the parent folder: api/target/vhp-information-model.war; 87 tests, 27 skipped (MySQL)
```

- `MappingLogicTest` (original, 15): mapping logic against a mock DAL.
- `PathRoleFilterTest` (4): the role filter alone, including the no-user case.
- `Tomcat11SmokeTest` (38): deploys `src/main/webapp` (real web.xml/context.xml) on embedded Tomcat 11.0.2. A test-only
  `org.voror.auth.casdoor.CasdoorAuthenticatorValve` takes the user and roles from `X-Test-User` / `X-Test-Roles` and reads
  `protected_paths` / `required_roles` like the real valve. Covers 401/403 for every servlet and role, routing of every
  endpoint (no DB, so they stop with a 500 at the DAL), the ported cache/config endpoints and error mapping.
- `IMClientTomcat11Test` (3): the ported `IMClient` (`../client`) against this webapp without a DB. The test valve also
  reads `Authorization: Bearer test:<user>:<roles>`, which is what IMClient sends: 403 without `vhp_im_client` (not
  retried), 401 for a bad token (retried once), and `vhp_im_client` gets through to the endpoint.
- `MySql84IntegrationTest` (21): every endpoint over HTTP against a **real MySQL 8.4**, through the app's own Hikari
  pool: lookups, auto-create, use counts, mapping (create then find), search paging and counts, TCT rebuild, document
  import, deflated drafts, the public TSV stream. Runs only with `-Dim.test.mysql.url`. **It drops and recreates the IM
  tables in that database**, so use a throwaway one.
- `IMClientMySql84IntegrationTest` (6, same opt-in and database): every `IMClient` method against this webapp and MySQL
  8.4, the contract between the two ports (incl. a term with `+`, `&`, `%` whose server-side hash proves it arrived
  intact). The two MySQL classes share one Hikari pool per JVM (`TestConnectionPools`: a pool registers a named
  shutdown hook, so a second one can't be built).

```bash
mvn -B test -pl api "-Dim.test.mysql.url=jdbc:mysql://127.0.0.1:33084/im_test?useSSL=false&allowPublicKeyRetrieval=true" -Dim.test.mysql.username=im_test -Dim.test.mysql.password=...
```

A throwaway 8.4 server that doesn't touch the installed one (run in a scratch folder):

```bash
"/c/Program Files/MySQL/MySQL Server 8.4/bin/mysqld.exe" --no-defaults --initialize-insecure --datadir=./data
"/c/Program Files/MySQL/MySQL Server 8.4/bin/mysqld.exe" --no-defaults --datadir=./data --port=33084 --bind-address=127.0.0.1 --mysqlx=OFF --console
```

Checked on 2026-11-18: all tests pass against MySQL 8.4.9 (78 since the term map fix; 87 since the IMClient tests, 2026-11-26). `WEB-INF/lib` has no `javax.servlet` API jar, no Jersey 2,
no hk2 2.x, no Keycloak and no PostgreSQL driver. The app overrides no library classes.

## Deploy

1. Tomcat 11 on Java 21, with the fixed `casdoor-tomcat-valve` (and `voror-common`, `endeavour-auth-client`) in `$CATALINA_BASE/lib`.
2. Config rows above (`information-model`: `database`, `auth`), environment `CONFIG_JDBC_*`.
3. Casdoor roles `vhp_im_api`, `vhp_im_management`, `vhp_im_client`, assigned to the users/service users that need them
   (the queue reader's service user needs `vhp_im_client`).
4. Drop `vhp-information-model.war` into `webapps`.

## Not verified

- Against the **live IM database** (schema reconstructed, see above), **real Casdoor** (stand-in valve in tests),
  a **real Tomcat 11** install (embedded 11.0.2 only), or a real `IMClient` call from the queue reader (the ported
  client is tested against this webapp only, with the test valve).
- `GET /management/documents/{path}/drafts` with a document path containing `//` or encoded slashes (Tomcat 11 rejects
  or normalises those by default); the paths seen (`InformationModel/dm/core`) are fine.

## Not ported

- `client` and `models` are the sibling modules `../client` and `../models` (since 2026-11-26). The JDK 8 library copies
  in `endeavour\InformationModel` stay, because transforms compiles against them (parent README).
- `database/*.sql` stay in `endeavour\InformationModel\database` (data scripts; see the MySQL notes about `03.tables.sql`).
- The command-line tools are the sibling modules `../TRUDImport`, `../ConceptExport`, `../IMv2Receiver`.
