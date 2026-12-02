# IMv2Receiver (Java 21 / MySQL 8.4)

Port of `InformationModel/IMv2Receiver` (2026-11-18). It imports value sets that IM2 publishes to S3 into the IM v1
database. It lists the bucket and sorts the files by the timestamp before the first `_` in the name. For each file
(TSV with a header: `set id`, `set name`, `member concept id`) it creates the `value_set` if needed, replaces its
`value_set_member` rows, and **deletes the file from S3**.

```
java -jar IMv2Receiver.jar
```

## Configuration

The config DB is read through Endeavour ConfigManager, with app_id `IMv2Receiver` and `global` as the fallback. Environment:
`CONFIG_JDBC_URL`, `CONFIG_JDBC_USERNAME`, `CONFIG_JDBC_PASSWORD`, and **`CONFIG_JDBC_CLASS=com.mysql.cj.jdbc.Driver`**
(ConfigManager defaults to PostgreSQL, and only the MySQL driver is bundled).

| app_id | config_id | config_data |
|---|---|---|
| `IMv2Receiver` | `database` | `{"url": "jdbc:mysql://host:3306/im", "username": "...", "password": "...", "class": "com.mysql.cj.jdbc.Driver", "min": 2, "max": 10, "timeoutms": 120000}` (`class`/`min`/`max`/`timeoutms` optional) |
| `IMv2Receiver` | `S3Config` | `{"bucket": "...", "region": "eu-west-2", "accessKey": "...", "secretKey": "..."}`. Keys are optional; without them the AWS default credential chain is used. **Without this row the tool uses bucket `im-inbound-dev` / `eu-west-2`** |
| `IMv2Receiver` or `global` | `logback` | logback XML. Optional, but without it the only logback.xml in the jar (configmanager's) logs at ERROR, so a normal run prints nothing |

On MySQL 8.4, either use TLS (the driver default) or add `useSSL=false&allowPublicKeyRetrieval=true` to the URLs.

## What changed

| Area | Change |
|---|---|
| Build | Fresh pom (parent `../pom.xml`), Java 21. The fat jar `target/IMv2Receiver.jar` keeps the same Main-Class |
| AWS SDK | Still **v1** (same API, no code change), now one version for everything: 1.12.780 via `aws-java-sdk-bom` (it was s3 1.12.261 plus core 1.12.159). Added `javax.xml.bind:jaxb-api` 2.3.1, which the SDK uses for Base64 on Java 11+. httpcore, joda-time and commons-codec are pinned back to the SDK's own versions, because the Endeavour BOM pins older ones |
| Dependencies | configmanager (PostgreSQL driver excluded), HikariCP declared directly (BOM 2.7.1), `mysql-connector-j` 8.4.0, httpclient 4.5.14 |
| Java code | **unchanged** |
| Tests | `io.findify:s3mock_2.13` (Akka-based, abandoned) and the unused `mockito-all` 1.8.1 are gone. `S3Stub` (`com.sun.net.httpserver`) serves ListObjects/GetObject/DeleteObject/PutObject. JUnit 4.13.2 |

## Tests

- `SetImporterTest`: the original two tests (filename sort, ListObjects), now on the stub, plus a download test.
- `SetImporterMySqlTest` (opt-in, `-Dim.test.mysql.url=...`): two files in the stub bucket. ConfigManager is pointed at an
  in-memory `database` row (`org.endeavourhealth.common.config.TestConfigManager`, test only), and the private `importFiles`
  runs against MySQL 8.4. It checks the processing order, value_set creation, member replacement, and that the files were deleted from S3.

## Verified by running the jar (2026-11-18)

With `CONFIG_JDBC_*` pointing at a MySQL 8.4.9 config DB holding the rows above: ConfigManager initialised, `S3Config` was
read, and the S3 client was built and called. Because the client always talks to real AWS, that call went to AWS.
The test bucket name doesn't exist, so it ended with `NoSuchBucket` and nothing was read or deleted. The import itself is covered by
`SetImporterMySqlTest`.

## Known gaps

- **AWS SDK for Java v1 reached end of support on 2025-12-31.** It still works on Java 21 (it prints a deprecation notice; set
  `AWS_JAVA_V1_DISABLE_DEPRECATION_ANNOUNCEMENT=true` to hide it). Moving to SDK v2 changes `SetImporter` and the test API, so it was left as a follow-up.
- There's no endpoint setting, so the tool can't be pointed at S3-compatible storage or a stub without a code change.

## Not verified

- A real S3 bucket with real IM2 files, and the real IM database (the value_set tables used in tests are reconstructed).
