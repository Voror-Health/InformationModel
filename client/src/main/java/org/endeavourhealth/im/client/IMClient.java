package org.endeavourhealth.im.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.endeavourhealth.common.utility.MetricsHelper;
import org.endeavourhealth.common.utility.MetricsTimer;
import org.endeavourhealth.im.client.auth.CasdoorServiceTokenProvider;
import org.endeavourhealth.im.client.auth.ServiceTokenProvider;
import org.endeavourhealth.im.models.mapping.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/**
 * Client for the IM API's {@code /client/*} endpoints, used by the transforms.
 *
 * <p>Ported 2026-11-26 from the original (InformationModel {@code client} 1.25-SNAPSHOT). The public static methods,
 * their arguments, results and exceptions are unchanged, and so are the paths and query parameters sent. What
 * changed is underneath:</p>
 * <ul>
 *     <li>HTTP: {@code java.net.http.HttpClient} (one shared client) instead of a new javax JAX-RS (Jersey 2) client
 *     per call, so it runs in javax and jakarta applications alike and leaks no connections.</li>
 *     <li>Token: a Casdoor service user ({@link IMClientConfig}: the {@code information-model}/{@code api-internal}
 *     row) instead of Keycloak; or the application's own token provider ({@link #setTokenProvider}). A 401 drops the
 *     cached token and retries once.</li>
 *     <li>Requests time out (default 60 s, {@code timeout-seconds}); the original waited for ever.</li>
 * </ul>
 */
public class IMClient {
    private static final Logger LOG = LoggerFactory.getLogger(IMClient.class);

    /** Marker an application can check to prove this (not the JDK 8 Endeavour library copy) is the class loaded. */
    private static final String VHP_PORT = "casdoor";

    private static final String base = "/client";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static volatile String imUrl;
    private static volatile ServiceTokenProvider tokenProvider;
    private static volatile Duration timeout = Duration.ofSeconds(IMClientConfig.DEFAULT_TIMEOUT_SECONDS);
    private static volatile HttpClient httpClient;

    // V1 / Code
    public static String getConceptIdForSchemeCode(String scheme, String code) throws Exception {
        try (MetricsTimer timer =MetricsHelper.recordTime("IMClient.getMappedCoreCodeForSchemeCode")) {
            Map<String, String> params = new HashMap<>();
            params.put("scheme", scheme);
            params.put("code", code);

            Reply response = get(getImUrl(), base + "/Concept/Id", params);

            if (response.getStatus() == 200) {
                String result = response.readString();
                return result.isEmpty() ? null : result;
            }
            else
                throw response.error();
        }
    }

    public static String getMappedCoreCodeForSchemeCode(String scheme, String code) throws Exception {
        return getMappedCoreCodeForSchemeCode(scheme, code, false);
    }

    public static String getMappedCoreCodeForSchemeCode(String scheme, String code, boolean snomedOnly) throws Exception {
        try (MetricsTimer timer =MetricsHelper.recordTime("IMClient.getMappedCoreCodeForSchemeCode")) {
            Map<String, String> params = new HashMap<>();
            params.put("scheme", scheme);
            params.put("code", code);
            params.put("snomedOnly", ((Boolean)snomedOnly).toString());

            Reply response = get(getImUrl(), base + "/Concept/Core/Code", params);

            if (response.getStatus() == 200) {
                String result = response.readString();
                return result.isEmpty() ? null : result;
            }
            else
                throw response.error();
        }
    }

    public static String getCodeForTypeTerm(String scheme, String context, String term) throws Exception  {
        return getCodeForTypeTerm(scheme, context, term, false);
    }

    public static String getCodeForTypeTerm(String scheme, String context, String term, boolean autoCreate) throws Exception  {
        try (MetricsTimer timer =MetricsHelper.recordTime("IMClient.getCodeForTypeTerm")) {
            Map<String, String> params = new HashMap<>();
            params.put("scheme", scheme);
            params.put("context", context);
            params.put("term", term);
            params.put("autoCreate", ((Boolean)autoCreate).toString());

            Reply response = get(getImUrl(), base + "/Term/Code", params);

            if (response.getStatus() == 200) {
                String result = response.readString();
                return result.isEmpty() ? null : result;
            }
            else
                throw response.error();
        }
    }

    // V2 / ConceptDbid
    public static Integer getConceptDbidForSchemeCode(String scheme, String code) throws Exception {
        return getConceptDbidForSchemeCode(scheme, code, null, false);
    }

    public static Integer getConceptDbidForSchemeCode(String scheme, String code, String term, boolean autoCreate) throws Exception {
        try (MetricsTimer timer =MetricsHelper.recordTime("IMClient.getConceptIdForSchemeCode")) {
            Map<String, String> params = new HashMap<>();
            params.put("scheme", scheme);
            params.put("code", code);
            params.put("autoCreate", ((Boolean)autoCreate).toString());
            params.put("term", term);

            Reply response = get(getImUrl(), base + "/Concept", params);

            if (response.getStatus() == 200)
                return response.readEntity(Integer.class);
            else
                throw response.error();
        }
    }

    public static Integer getMappedCoreConceptDbidForSchemeCode(String scheme, String code) throws Exception {
        try (MetricsTimer timer =MetricsHelper.recordTime("IMClient.getMappedCoreConceptIdForSchemeCode")) {
            Map<String, String> params = new HashMap<>();
            params.put("scheme", scheme);
            params.put("code", code);

            Reply response = get(getImUrl(), base + "/Concept/Core", params);

            if (response.getStatus() == 200)
                return response.readEntity(Integer.class);
            else
                throw response.error();
        }
    }

    public static String getCodeForConceptDbid(Integer conceptDbid) throws Exception {
        try (MetricsTimer timer =MetricsHelper.recordTime("IMClient.getCodeForConceptId")) {
            Map<String, String> params = new HashMap<>();
            params.put("dbid", conceptDbid.toString());

            Reply response = get(getImUrl(), base + "/Concept/Code", params);

            if (response.getStatus() == 200)
                return response.readString();
            else
                throw response.error();
        }
    }

    public static Integer getConceptDbidForTypeTerm(String type, String term) throws Exception {
        return getConceptDbidForTypeTerm(type, term, false);
    }

    public static Integer getConceptDbidForTypeTerm(String type, String term, boolean autoCreate) throws Exception {
        try (MetricsTimer timer =MetricsHelper.recordTime("IMClient.getConceptIdForTypeTerm")) {
            Map<String, String> params = new HashMap<>();
            params.put("type", type);
            params.put("term", term);
            params.put("autoCreate", ((Boolean)autoCreate).toString());

            Reply response = get(getImUrl(), base + "/Term", params);

            if (response.getStatus() == 200)
                return response.readEntity(Integer.class);
            else
                throw response.error();
        }
    }

    public static Integer getMappedCoreConceptDbidForTypeTerm(String type, String term) throws Exception {
        try (MetricsTimer timer =MetricsHelper.recordTime("IMClient.getConceptIdForTypeTerm")) {
            Map<String, String> params = new HashMap<>();
            params.put("type", type);
            params.put("term", term);

            Reply response = get(getImUrl(), base + "/Term/Core", params);

            if (response.getStatus() == 200)
                return response.readEntity(Integer.class);
            else
                throw response.error();
        }
    }

    // Mapping API

    public static MapResponse getMapProperty(MapColumnRequest mapColumnRequest) throws Exception {
        try (MetricsTimer timer =MetricsHelper.recordTime("IMClient.getMapProperty")) {
            MapRequest request = new MapRequest()
                .setMapColumnRequest(mapColumnRequest);

            Reply response = post(getImUrl(), base + "/Mapping", request);

            if (response.getStatus() == 200)
                return response.readEntity(MapResponse.class);
            else
                throw response.error();
        }
    }

    public static MapResponse getMapPropertyValue(MapColumnValueRequest mapColumnValueRequest) throws Exception {
        try (MetricsTimer timer = MetricsHelper.recordTime("IMClient.getMapPropertyValue")) {
            MapRequest request = new MapRequest()
                .setMapColumnValueRequest(mapColumnValueRequest);

            Reply response = post(getImUrl(), base + "/Mapping", request);

            if (response.getStatus() == 200)
                return response.readEntity(MapResponse.class);
            else
                throw response.error();
        }
    }

    // Valueset API
    public static Boolean isSchemeCodeInVSet(String scheme, String code, String vSet) throws Exception {
        try (MetricsTimer timer =MetricsHelper.recordTime("IMClient.isSchemeCodeInVSet")) {
            Map<String, String> params = new HashMap<>();
            params.put("code", code);
            params.put("scheme", scheme);
            params.put("valueset", vSet);

            Reply response = get(getImUrl(), base + "/ValueSet", params);

            if (response.getStatus() == 200)
                return response.readEntity(Boolean.class);
            else
                throw response.error();
        }
    }

    // ===================== configuration (new in the port) =====================

    /**
     * Use this token provider instead of the one built from the {@code information-model}/{@code api-internal} row,
     * e.g. an application's own Casdoor service token (its service user then needs {@code vhp_im_client}).
     * {@code null} goes back to the config row.
     */
    public static void setTokenProvider(ServiceTokenProvider provider) {
        tokenProvider = provider;
    }

    /** Use this IM API base URL instead of the {@code api} config row. {@code null} goes back to the config row. */
    public static void setImUrl(String url) {
        imUrl = url;
    }

    /** Request timeout when the token provider is set with {@link #setTokenProvider} (default 60 s). */
    public static void setTimeout(Duration requestTimeout) {
        timeout = requestTimeout == null ? Duration.ofSeconds(IMClientConfig.DEFAULT_TIMEOUT_SECONDS) : requestTimeout;
    }

    // Private/common/helper methods
    private static Reply get(String url, String path, Map<String, String> params) throws Exception {
        StringBuilder query = new StringBuilder();
        if (params != null && !params.isEmpty()) {
            for (Map.Entry<String, String> entry: params.entrySet()) {
                if (entry.getValue() != null) {
                    query.append(query.length() == 0 ? '?' : '&')
                        .append(encode(entry.getKey())).append('=').append(encode(entry.getValue()));
                }
            }
        }

        URI uri = URI.create(join(url, path) + query);
        return send(() -> HttpRequest.newBuilder(uri).GET());
    }

    private static Reply post(String url, String path, Object body) throws Exception {
        URI uri = URI.create(join(url, path));
        String json = MAPPER.writeValueAsString(body);
        return send(() -> HttpRequest.newBuilder(uri)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8)));
    }

    private interface RequestFactory {
        HttpRequest.Builder create();
    }

    private static Reply send(RequestFactory factory) throws Exception {
        ServiceTokenProvider tokens = getTokenProvider();
        Reply reply = sendOnce(factory, tokens);
        if (reply.getStatus() == 401) {
            // token revoked or expired early: get a new one and try once more
            LOG.info("IM API returned 401 for {}; retrying with a new token", reply.uri);
            tokens.invalidate();
            reply = sendOnce(factory, tokens);
        }
        return reply;
    }

    private static Reply sendOnce(RequestFactory factory, ServiceTokenProvider tokens) throws Exception {
        HttpRequest request = factory.create()
            .timeout(timeout)
            .header("Accept", "application/json, text/plain, */*")
            .header("Authorization", "Bearer " + tokens.getAccessToken())
            .build();
        HttpResponse<String> response = getHttpClient().send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return new Reply(request.uri(), response.statusCode(), response.body());
    }

    /** As Jersey's {@code target(url).path(path)}: exactly one slash between the two. */
    private static String join(String url, String path) {
        String u = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
        return u + (path.startsWith("/") ? path : "/" + path);
    }

    /** Query parameter encoding as the original (Jersey QUERY_PARAM_SPACE_ENCODED): space as %20, '+' as %2B. */
    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String getImUrl() {
        String url = imUrl;
        if (url == null) {
            url = IMClientConfig.imUrlFromConfigManager();
            imUrl = url;
        }
        return url;
    }

    private static HttpClient getHttpClient() {
        HttpClient client = httpClient;
        if (client == null) {
            synchronized (IMClient.class) {
                if (httpClient == null) {
                    httpClient = HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(10))
                        .followRedirects(HttpClient.Redirect.NORMAL)
                        .build();
                }
                client = httpClient;
            }
        }
        return client;
    }

    private static ServiceTokenProvider getTokenProvider() throws Exception {
        ServiceTokenProvider provider = tokenProvider;
        if (provider == null) {
            synchronized (IMClient.class) {
                if (tokenProvider == null) {
                    IMClientConfig config = IMClientConfig.fromConfigManager();
                    LOG.info("IMClient authenticates with Casdoor: {}", config);
                    timeout = config.timeout();
                    tokenProvider = new CasdoorServiceTokenProvider(getHttpClient(), config.casdoorEndpoint(),
                        config.clientId(), config.clientSecret(), config.username(), config.password(),
                        config.timeout(), Clock.systemUTC());
                }
                provider = tokenProvider;
            }
        }
        return provider;
    }

    /** What the original read from a JAX-RS {@code Response}. */
    private static final class Reply {
        private final URI uri;
        private final int status;
        private final String body;

        Reply(URI uri, int status, String body) {
            this.uri = uri;
            this.status = status;
            this.body = body == null ? "" : body;
        }

        int getStatus() {
            return status;
        }

        /** {@code readEntity(String.class)}: the body, "" when empty. */
        String readString() {
            return body;
        }

        /** {@code readEntity(X.class)}: null for an empty body (the API's 200 + empty body for "not found"). */
        <T> T readEntity(Class<T> type) throws IOException {
            if (body.isBlank())
                return null;
            return MAPPER.readValue(body, type);
        }

        /** {@code new IOException(response.readEntity(String.class))}, with the status when the body is empty. */
        IOException error() {
            return new IOException(body.isEmpty() ? "HTTP " + status + " from " + uri : body);
        }
    }
}
