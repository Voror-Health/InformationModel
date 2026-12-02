package org.endeavourhealth.im.client;

import com.fasterxml.jackson.databind.JsonNode;
import org.endeavourhealth.common.config.ConfigManager;

import java.time.Duration;

/**
 * Where IMClient finds the IM API and how it authenticates.
 *
 * <ul>
 *     <li>IM API base URL: config row {@code api} of the calling application's app_id (or {@code global}),
 *     unchanged from the original, e.g. {@code https://<host>/vhp-information-model}.</li>
 *     <li>Casdoor service identity: config row {@code api-internal} of app_id {@code information-model} (the row the
 *     original read its Keycloak settings from). It now holds:
 * <pre>
 * {
 *   "username": "svc-im-client", "password": "...",                 (Casdoor service user, password grant;
 *                                                                     needs the vhp_im_client role)
 *   "casdoor-endpoint": "...", "client-id": "...", "client-secret": "...",
 *                                (optional: default from the information-model 'auth' row, the valve's row)
 *   "timeout-seconds": 60        (optional: token and IM request timeout)
 * }
 * </pre></li>
 * </ul>
 *
 * <p>The old Keycloak fields ({@code auth-server-url}, {@code realm}) are not used. A row that has only those
 * fails with a message saying what to add. Without {@code username} the client_credentials grant is used, but
 * Casdoor application tokens carry no roles, so the IM API refuses them (docs/casdoor-app-tokens-and-roles.md).</p>
 */
public record IMClientConfig(String casdoorEndpoint,
                             String clientId,
                             String clientSecret,
                             String username,
                             String password,
                             Duration timeout) {

    public static final String URL_CONFIG_ID = "api";
    public static final String IM_APP_ID = "information-model";
    public static final String AUTH_CONFIG_ID = "api-internal";
    public static final String CASDOOR_CONFIG_ID = "auth";
    static final long DEFAULT_TIMEOUT_SECONDS = 60;

    public static String imUrlFromConfigManager() {
        String url = ConfigManager.getConfiguration(URL_CONFIG_ID);
        if (url == null || url.isBlank())
            throw new IllegalStateException(ConfigManager.getAppId() + "/" + URL_CONFIG_ID + " configuration not found!");
        return url.trim();
    }

    public static IMClientConfig fromConfigManager() throws Exception {
        JsonNode service = ConfigManager.getConfigurationAsJson(AUTH_CONFIG_ID, IM_APP_ID);
        if (service == null)
            throw new IllegalStateException(IM_APP_ID + "/" + AUTH_CONFIG_ID + " configuration not found!");
        return fromJson(service, ConfigManager.getConfigurationAsJson(CASDOOR_CONFIG_ID, IM_APP_ID));
    }

    static IMClientConfig fromJson(JsonNode service, JsonNode auth) {
        String endpoint = firstNonBlank(service, auth, "casdoor-endpoint");
        String clientId = firstNonBlank(service, auth, "client-id");
        String clientSecret = firstNonBlank(service, auth, "client-secret");
        if (endpoint == null || clientId == null || clientSecret == null) {
            String hint = service.hasNonNull("auth-server-url")
                    ? " The row still has the Keycloak settings (auth-server-url/realm), which are no longer used."
                    : "";
            throw new IllegalStateException("IMClient needs casdoor-endpoint, client-id and client-secret in the "
                    + IM_APP_ID + "/" + AUTH_CONFIG_ID + " or " + IM_APP_ID + "/" + CASDOOR_CONFIG_ID + " config." + hint);
        }
        // the service user is only taken from api-internal, never from the shared auth row
        String username = blankToNull(service.path("username").asText(""));
        String password = blankToNull(service.path("password").asText(""));
        if (username != null && password == null)
            throw new IllegalStateException("'password' must be set in " + IM_APP_ID + "/" + AUTH_CONFIG_ID + " when 'username' is");
        long timeoutSeconds = service.path("timeout-seconds").asLong(DEFAULT_TIMEOUT_SECONDS);
        return new IMClientConfig(endpoint, clientId, clientSecret, username, password, Duration.ofSeconds(timeoutSeconds));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private static String firstNonBlank(JsonNode primary, JsonNode fallback, String field) {
        String value = primary == null ? "" : primary.path(field).asText("");
        if (value.isBlank() && fallback != null)
            value = fallback.path(field).asText("");
        return value.isBlank() ? null : value;
    }

    @Override
    public String toString() {
        // never log the client secret or password
        return "IMClientConfig[casdoorEndpoint=" + casdoorEndpoint + ", clientId=" + clientId
                + ", grant=" + (username == null ? "client_credentials" : "password as " + username)
                + ", timeout=" + timeout + "]";
    }
}
