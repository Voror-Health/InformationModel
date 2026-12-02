# vhp-information-model

The Endeavour [InformationModel](https://github.com/endeavourhealth/InformationModel) repository ported to
**Java 21 / Tomcat 11 (Jakarta EE) / Casdoor / MySQL 8.4**: the IM API, its client library and wire models, and its three
command-line tools, in one Maven build. Packages, endpoints, `app_id`s and jar names are the original ones. The module folders use the
original repository's names, so the port lines up with our clone `Voror-Health/InformationModel` when it is merged
there (see the last section).

| Module | Builds | Main class / entry | Config (config DB) | README |
|---|---|---|---|---|
| `models` | `models/target/vhp-im-models-1.0-SNAPSHOT.jar` | library: the JSON request/response classes of the IM API | none | (sources unchanged; `WireFormatTest`) |
| `client` | `client/target/vhp-im-client-1.0-SNAPSHOT.jar` | library: `org.endeavourhealth.im.client.IMClient` | `api` (caller's), `information-model`/`api-internal` | [client/README.md](client/README.md) |
| `api` | `api/target/vhp-information-model.war` | Tomcat 11 webapp, context `/vhp-information-model` | app_id `information-model` | [api/README.md](api/README.md) |
| `TRUDImport` | `TRUDImport/target/TRUDImport.jar` | `org.endeavourhealth.informationmodel.TRUDImport` | none (JDBC URL argument) | [TRUDImport/README.md](TRUDImport/README.md) |
| `ConceptExport` | `ConceptExport/target/ConceptExport.jar` | `org.endeavourhealth.im.ConceptExport` | app_id `concept-export` | [ConceptExport/README.md](ConceptExport/README.md) |
| `IMv2Receiver` | `IMv2Receiver/target/IMv2Receiver.jar` | `org.endeavourhealth.im.imv2receiver.IM2Receiver` | app_id `IMv2Receiver` | [IMv2Receiver/README.md](IMv2Receiver/README.md) |

The three tool jars are runnable fat jars (`java -jar`); `models` and `client` are plain library jars. The tools never ran under Tomcat or used Keycloak, so their port is the
build (fresh poms, Endeavour BOM imported last, MySQL Connector/J 8.4 as for the api, `release 21`) and new tests. **No main Java class of
the tools changed**; the only main-source change is one `@var :=` line in `TRUDImport/src/main/database/patch_live.sql`.

## Layout compared with the original repository

| Original | Here | Notes |
|---|---|---|
| `pom.xml` (`informationmodel` 1.25-SNAPSHOT, all seven modules) | `pom.xml` (`vhp-information-model-parent` 1.0-SNAPSHOT) | shared versions and plugin settings only |
| `api/` + `common/` | `api/` | one WAR module; `common`'s DAL/logic/cache are in `api/src/main/java/org/endeavourhealth/im/{dal,logic,cache}` |
| `TRUDImport/`, `ConceptExport/`, `IMv2Receiver/` | same | sources copied unchanged |
| `models/`, `client/` | same | `models` unchanged; `IMClient` ported to java.net.http + Casdoor with the same public API. The JDK 8 copies in `..\endeavour\InformationModel` stay for the transforms build (item 9) |
| `database/*.sql` | not here | hand-run data/mapping scripts, still in `..\endeavour\InformationModel\database` |
| `appspec.yml`, `buildspec.yml`, `aws_scripts/` | `.github/workflows/release.yml` | AWS CodeBuild/CodeDeploy replaced by a GitHub release (generated from `..\ci\app-release.yml.template`) |
| `api/src/test/ConceptCalc.http`, `common/*.json` | not here | see "Review before merging" |

Until 2026-11-26 the tools were a separate project, `vhp-im-tools` (parent `vhp-im-tools`, lower-case module folders).

## Build and test

```bash
export JAVA_HOME="/c/Program Files/Java/jdk-21.0.10"; export PATH="$JAVA_HOME/bin:$PATH"
mvn -B package                 # 119 tests, 30 skipped without MySQL (models 2, client 22, api 87/27, tools 8/3)
mvn -B package -pl api         # one module
```

Surefire counts a tools test class that is skipped in `@BeforeClass` as one test, so the tools report 8 tests without
MySQL and 12 with it; the whole build is 123 with MySQL.

The opt-in MySQL 8.4 tests take one set of properties for all modules. Use a **throwaway server**: the api test drops
and recreates the IM tables in the URL's database (which must exist), and the tools' tests create and drop their own
`vhp_im_tools_it_*` databases plus TRUDImport's fixed `im_patch` schema, so the user needs CREATE/DROP DATABASE and,
for TRUDImport, `SYSTEM_VARIABLES_ADMIN` and LOCAL INFILE (TRUDImport's test only runs on Windows):

```bash
"/c/Program Files/MySQL/MySQL Server 8.4/bin/mysqld.exe" --no-defaults --initialize-insecure --datadir=./data
"/c/Program Files/MySQL/MySQL Server 8.4/bin/mysqld.exe" --no-defaults --datadir=./data --port=33084 --bind-address=127.0.0.1 --mysqlx=OFF --console
"/c/Program Files/MySQL/MySQL Server 8.4/bin/mysql.exe" -h127.0.0.1 -P33084 -uroot -e "CREATE DATABASE im_test"
mvn -B package "-Dim.test.mysql.url=jdbc:mysql://127.0.0.1:33084/im_test?useSSL=false&allowPublicKeyRetrieval=true" -Dim.test.mysql.username=root -Dim.test.mysql.password=
```

Checked on 2026-11-26 after the merge: all 90 tests pass against MySQL 8.4.9 (123 after `models` and `client` were added the same day), and the resolved runtime dependencies of
each module are the same as before the merge (`mvn dependency:list`). `WEB-INF/lib` has no `javax.servlet` API jar, no
Jersey 2, no hk2 2.x, no Keycloak and no PostgreSQL driver.

Release files (`.github/workflows/release.yml`, on a `v*` tag): the WAR and the three jars, plus `SHA256SUMS`. On every
push (not pull requests) the workflow also deploys `models`, `client` and this parent pom to the repository's GitHub
Packages, for vhp-queuereader.

## Review before merging (2026-11-26)

All Java code of the original `api`, `common`, `models`, `client`, `TRUDImport`, `ConceptExport` and `IMv2Receiver` modules is here. A diff
against `..\endeavour\InformationModel` shows only the documented changes: javax → jakarta imports, the common/api
classes replaced by `api/.../framework`, `CommonJDBCDAL.search` (COUNT instead of `SQL_CALC_FOUND_ROWS`), the
`ConnectionPool` test hook, the term map import fix (`IMManagementJDBCDAL.importTermMaps`), one line of
`patch_live.sql`, and `IMClient`'s transport and token (client/README.md). What still needs a decision or work:

**Needed before going live**

1. **The live IM schema is not in any source.** All MySQL tests run against `api/src/test/resources/mysql/im-schema-reconstructed.sql`,
   rebuilt from the DAL's SQL. Take `mysqldump --no-data` of the live IM database, compare it with the reconstructed file,
   and commit the real DDL (it would also be the `DB_DIRS` content of the release).
2. **Context path.** The original was deployed as `webapps/information-model` (`/information-model/client/...`); the
   port is `/vhp-information-model`. Update the callers' `api` config rows (transforms' `IMClient` in vhp-queuereader)
   or deploy the WAR as `information-model.war`.
3. **Deployment of the tools.** CodeDeploy put `IMv2Receiver.jar` in `/opt/IMv2Receiver/bin` and `ConceptExport.jar` in
   `/opt/ConceptExport/bin`; the GitHub release now carries them, but the test-system deploy script doesn't install them
   yet. How IMv2Receiver was scheduled isn't recorded anywhere in the repository (ConceptExport's weekly cron is).
4. **Casdoor roles** `vhp_im_api`, `vhp_im_management`, `vhp_im_client` (the queue reader's service user needs
   `vhp_im_client`), and the fixed valve (2026-11-16 or later) in Tomcat's lib. See api/README.md.

**Recommended**

5. ~~One MySQL driver~~ (done 2026-11-26): `api` moved from `mysql:mysql-connector-java` 8.0.19 (2020, from the Endeavour BOM)
   to `com.mysql:mysql-connector-j` 8.4.0, the parent-managed version the tools use. The WAR's runtime dependencies
   changed only in the driver and its `protobuf-java` (3.6.1 → 3.25.1); all 90 tests pass against MySQL 8.4.9.
6. **AWS SDK v1** (IMv2Receiver) reached end of support on 2025-12-31. Moving to v2 changes `SetImporter` and its tests.
7. **TRUDImport only finds RF2 files on Windows** (`\` in its file patterns). Fix it if it will run on the Linux servers.
8. **Version.** The original was 1.25-SNAPSHOT (and `models` still is); this build is 1.0-SNAPSHOT. Pick the version
   line to continue on before tagging the first release.

**Not carried over (decide on merge)**

9. `models` and `client` are now modules of this build (2026-11-26): `models` unchanged, `IMClient` on java.net.http
   with a Casdoor service user, same public API (`javap` diff: three setters added). **vhp-queuereader runs this copy**
   (2026-11-26): it depends on `org.endeavourhealth.im:vhp-im-client` / `vhp-im-models` 1.0-SNAPSHOT and excludes the 1.25 that
   transforms brings, and passes its own Casdoor token with `IMClient.setTokenProvider`. This repository's workflow
   publishes these two (artifactIds `vhp-im-*` since 2026-12-02: the library's names belong to vhp-libraries on GitHub
   Packages) and the parent pom to its GitHub Packages on every push (`DEPLOY_MODULES`), which the
   queue reader's workflow reads. The **JDK 8 copies in `..\endeavour\InformationModel` stay**: transforms is built
   with JDK 8 and compiles against them, and vhp-messaging-api / vhp-dds-ui still bundle them (unused there: they are
   javax and would not work in Tomcat 11). A change to the models' public API therefore has to be made in both copies.
10. `database/` (51 hand-run data and mapping scripts plus 23 in `archive/`): no code reads them. Keep them in the merged
    repository as they are; `03.tables.sql` doesn't run on 8.4 and no longer matches the DAL (api/README.md).
11. `api/src/test/ConceptCalc.http`: calls an endpoint that no longer exists (`/api/Concept/Rules/Execute`), and contains a
    2018 Keycloak bearer token with a named person's details. Delete it on merge. It is already in the public history
    of the Endeavour repository, and the token expired long ago.
12. `common/*.json` (10 query/expression examples for IM v2): no code uses them. Keep or drop.
13. common/api endpoints that were never IM functionality (`security/*`, `audit/*`, `userManager/*`, `/public/wellknown/*`,
    Swagger listing): not ported. The IM has no front end in the repository (the original README's Angular
    `FrontEnd` folder no longer exists), so no caller is known.

**Kept from the original on purpose** (pinned by tests, see each README): 200 with an empty body for not-found,
bare 500s on text/plain endpoints, `RebuildTCT` without `?force=` failing, TRUDImport not writing a new concept's own
"is a" rows and keeping deprecated relationships in the closure, ConceptExport's `Runtime.exec` output handling, and
the substring origin match in `CORSFilter`. CORS preflight (`OPTIONS`) on the protected paths gets the valve's 401
without CORS headers, which only matters if a browser front end ever calls the API directly.

**Not verified:** the live IM and reference databases, real Casdoor, a real Tomcat 11 install, a real `IMClient` call
from the queue reader (the ported client is tested against this webapp with the test valve; the original
`client/src/test` tests, now opt-in, need a running IM), a real S3 bucket, a real
RF2 release, and a GitHub Actions run of the workflow.

## Merging into Voror-Health/InformationModel

`Voror-Health/InformationModel` `master` is at the same commit as `endeavourhealth/InformationModel` `master`
(`253cc8d`, checked with `git ls-remote` on 2026-11-26). The workflow already builds the `voror-java21` branch, so a
suggested route is:

1. Branch `voror-java21` from `master`.
2. Move `common/src/main/java/**` and `common/src/test/java/**` into `api/src/...` first, as a commit of its own
   (`git mv`), so git keeps the file history of the DAL. Then copy this folder over the checkout.
3. `IMv2Receiver/README.MD` → `README.md` is a case-only rename: on Windows use `git mv IMv2Receiver/README.MD IMv2Receiver/tmp.md`
   then `git mv IMv2Receiver/tmp.md IMv2Receiver/README.md`.
4. Delete `appspec.yml`, `buildspec.yml`, `aws_scripts/`, `api/src/test/ConceptCalc.http`, the emptied `common/`, and
   decide about `database/` and `common/*.json` (items 10 and 12). `models/` and `client/` are replaced by this folder's
   copies (`src/main` keeps its file history; the original client tests stay and new ones are added). Keep `LICENSE` (Apache 2.0).
5. Push the branch and let the workflow run; it needs read access to the vhp-libraries packages (`..\ci\README.md`).
