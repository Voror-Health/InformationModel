# client: IMClient (Java 21 / Casdoor)

`org.endeavourhealth.im.client.IMClient`: the static helper the transforms call to look concepts up in the IM API
(`/client/*` endpoints of the `api` module), e.g. `getConceptDbidForSchemeCode`, `getMappedCoreCodeForSchemeCode`,
`getCodeForTypeTerm`, `getMapPropertyValue`, `isSchemeCodeInVSet`. Ported on 2026-11-26 from the original `client`
module (1.25-SNAPSHOT, copied from `..\..\endeavour\InformationModel\client`).

## What changed

| | Original | Here |
|---|---|---|
| Public API | 15 static methods | **the same** (`javap -public` diff: only the three setters below were added) |
| Paths, query parameters, bodies | | unchanged (pinned by `IMClientTest` and the api module's `IMClientMySql84IntegrationTest`) |
| HTTP | a new javax JAX-RS (Jersey 2) `Client` per call, never closed | one shared `java.net.http.HttpClient`; no JAX-RS, so it works in javax and jakarta applications alike |
| Token | `KeycloakClient` (common `security`), password grant to Keycloak | Casdoor service user, password grant (`auth/CasdoorServiceTokenProvider`, copied from vhp-queuereader), or the application's own token (`setTokenProvider`) |
| 401 | reported | the cached token is dropped and the call retried once |
| Timeouts | none (a stuck IM blocked the transform for ever) | 10 s connect, 60 s per request (`timeout-seconds`) |
| Error message | `IOException(<body>)` | the same; `HTTP <status> from <url>` when the body is empty |
| Dependencies | models, common security, utility, Jersey 2, javax.ws.rs, Keycloak, MySQL driver (unused) | models, configmanager, utility (MetricsHelper), Jackson, slf4j |

Not changed: an empty 200 body still means "not found" (`null`, except `getCodeForConceptDbid`, which returns `""` as the
original did), query values are encoded as before (space `%20`, `+` `%2B`), and `MetricsHelper` timings keep their names
(including the original's mismatched ones, e.g. `getConceptIdForSchemeCode` records `IMClient.getMappedCoreCodeForSchemeCode`).
As before, ConfigManager must be initialised first (MetricsHelper and the config rows need the app_id).

## Configuration

| Row (app_id) | Used for | Content |
|---|---|---|
| `api` (the calling application's, or `global`) | IM base URL, unchanged | e.g. `https://<host>/vhp-information-model` (the original was deployed as `/information-model`) |
| `api-internal` (`information-model`) | Casdoor service user (the original read Keycloak settings here) | `{"username": "svc-im-client", "password": "...", "casdoor-endpoint": "...", "client-id": "...", "client-secret": "...", "timeout-seconds": 60}` |
| `auth` (`information-model`) | default for `casdoor-endpoint` / `client-id` / `client-secret` | the IM webapp's valve row; its user fields are never used |

The service user needs the Casdoor role **`vhp_im_client`**. The old `auth-server-url` / `realm` fields are ignored; a row
with only those fails on the first call with a message saying what to add. A row can hold both sets of fields while the
library copy and this copy are both in use (the library copy in vhp-queuereader ignores the Casdoor ones, this one the
Keycloak ones).

An application that already has a Casdoor service identity can skip the row:

```java
IMClient.setTokenProvider(new ServiceTokenProvider() {          // org.endeavourhealth.im.client.auth
    public String getAccessToken() throws Exception { return CasdoorServiceAuth.getInstance().getAccessToken(); }
    public void invalidate() { CasdoorServiceAuth.getInstance().invalidate(); }
});
```

`setImUrl(String)` overrides the `api` row and `setTimeout(Duration)` the timeout (both mainly for tests; `null` goes back
to the config). The private `VHP_PORT` field marks this copy, for an application that wants to check at start-up that
it isn't running the JDK 8 library copy (as vhp-queuereader does with its overrides).

## Who uses it

- **vhp-queuereader** (since 2026-11-26): the transforms (`endeavour\Transforms`: 10 classes name `IMClient`, mostly
  through `IMHelper`; 27 use the models or the client) and the routines `CQC` and `SpecialRoutines` run this copy. The
  queue reader declares `vhp-im-client` / `vhp-im-models` 1.0-SNAPSHOT, excludes the 1.25 that transforms brings, and passes its
  own Casdoor service token (`IMClient.setTokenProvider`), so it doesn't use the `api-internal` row. Transforms is still
  compiled (JDK 8) against the library copy in `endeavour\InformationModel\client`; the public API is the same, so
  that works. vhp-messaging-api and vhp-dds-ui still bundle the library copy (unused: javax, it would not work in Tomcat 11).
- The `api` module's tests (`IMClientTomcat11Test`, `IMClientMySql84IntegrationTest`), which run this copy against the
  real webapp.

## Tests

`mvn -B package -pl client -am`: 22 tests, no database or network.

- `IMClientTest` (12): every method against a `com.sun.net.httpserver` stub of the IM API: paths, query parameters and
  their encoding, the JSON body of `Mapping`, empty-body and error handling, the 401 retry.
- `IMClientConfigTest` (6): the `api-internal` / `auth` rows, including an old Keycloak-only row and that secrets don't
  appear in `toString`.
- `CasdoorServiceTokenProviderTest` (4): the token request (password and client_credentials grants), caching, Casdoor errors.

The original tests (`ReadOnlyTests`, `ReadWriteTests`, `V1ReadOnlyTests`, `V1WriteTests`, `MappingTests`,
`ValueSetTests`, unchanged) call a running IM through a real config DB and expect the dbids of Endeavour's live IM, so
they are skipped unless asked for. `ReadWriteTests`, `V1WriteTests` and `MappingTests` create draft concepts there:

```bash
mvn -B test -pl client -am -Dim.test.client.live "-Dim.test.client.config.url=jdbc:mysql://..." -Dim.test.client.config.username=... -Dim.test.client.config.password=...
```

## Not verified

A call through real Casdoor and the real valve, a deployed IM, and the transforms' IM lookups in the queue reader
(its tests stop at a stub IM).
