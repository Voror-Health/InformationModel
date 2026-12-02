package org.endeavourhealth.im.client.auth;

import org.endeavourhealth.im.client.StubServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

/** The Casdoor token request IMClient makes (password grant as the service user) and its caching. */
class CasdoorServiceTokenProviderTest {

    private static final String TOKEN_PATH = "/api/login/oauth/access_token";

    private StubServer casdoor;
    private MutableClock clock;

    @BeforeEach
    void setUp() throws Exception {
        casdoor = new StubServer();
        clock = new MutableClock();
    }

    @AfterEach
    void tearDown() {
        casdoor.close();
    }

    private CasdoorServiceTokenProvider provider(String username, String password) {
        return new CasdoorServiceTokenProvider(HttpClient.newHttpClient(), casdoor.url("/"), "cid", "c secret&",
                username, password, Duration.ofSeconds(5), clock);
    }

    private static Map<String, String> form(String body) {
        Map<String, String> m = new TreeMap<>();
        for (String pair : body.split("&")) {
            String[] kv = pair.split("=", 2);
            m.put(kv[0], URLDecoder.decode(kv[1], StandardCharsets.UTF_8));
        }
        return m;
    }

    @Test
    void passwordGrantAndCaching() throws Exception {
        casdoor.reply(TOKEN_PATH, 200, "application/json", "{\"access_token\":\"t1\",\"expires_in\":3600}")
               .reply(TOKEN_PATH, 200, "application/json", "{\"access_token\":\"t2\",\"expires_in\":3600}");
        CasdoorServiceTokenProvider p = provider("svc-im-client", "p&w d");

        assertEquals("t1", p.getAccessToken());
        StubServer.Recorded r = casdoor.last();
        assertEquals("POST", r.method());
        assertEquals(TOKEN_PATH, r.rawPath());
        assertEquals(Map.of("grant_type", "password", "username", "svc-im-client", "password", "p&w d",
                "client_id", "cid", "client_secret", "c secret&"), form(r.body()));

        // cached until a minute before expiry
        clock.advance(Duration.ofMinutes(58));
        assertEquals("t1", p.getAccessToken());
        assertEquals(1, casdoor.requests().size());
        clock.advance(Duration.ofMinutes(1).plusSeconds(1));
        assertEquals("t2", p.getAccessToken());
        assertEquals(2, casdoor.requests().size());
    }

    @Test
    void invalidateFetchesANewToken() throws Exception {
        casdoor.reply(TOKEN_PATH, 200, "application/json", "{\"access_token\":\"t1\",\"expires_in\":3600}")
               .reply(TOKEN_PATH, 200, "application/json", "{\"access_token\":\"t2\",\"expires_in\":3600}");
        CasdoorServiceTokenProvider p = provider("svc-im-client", "pw");
        assertEquals("t1", p.getAccessToken());
        p.invalidate();
        assertEquals("t2", p.getAccessToken());
    }

    @Test
    void clientCredentialsWithoutAUser() throws Exception {
        casdoor.reply(TOKEN_PATH, 200, "application/json", "{\"access_token\":\"app\",\"expires_in\":3600}");
        assertEquals("app", provider(null, null).getAccessToken());
        Map<String, String> f = form(casdoor.last().body());
        assertEquals("client_credentials", f.get("grant_type"));
        assertFalse(f.containsKey("username"));
    }

    @Test
    void casdoorErrorsAreReportedWithoutSecrets() {
        // Casdoor reports bad credentials as 200 with an error field
        casdoor.reply(TOKEN_PATH, 200, "application/json", "{\"error\":\"invalid_grant\",\"error_description\":\"invalid username or password\"}");
        Exception e = assertThrows(Exception.class, () -> provider("svc-im-client", "secret-pw").getAccessToken());
        assertTrue(e.getMessage().contains("invalid_grant"), e.getMessage());
        assertFalse(e.getMessage().contains("secret-pw"), e.getMessage());

        casdoor.reply(TOKEN_PATH, 500, "text/plain", "boom");
        e = assertThrows(Exception.class, () -> provider("svc-im-client", "secret-pw").getAccessToken());
        assertTrue(e.getMessage().contains("HTTP 500"), e.getMessage());
    }

    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-11-26T10:00:00Z");

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
