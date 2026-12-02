package org.endeavourhealth.im.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

/** How the information-model {@code api-internal} (and {@code auth}) rows become IMClient's Casdoor settings. */
class IMClientConfigTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static JsonNode json(String s) throws Exception {
        return JSON.readTree(s);
    }

    @Test
    void everythingInApiInternal() throws Exception {
        IMClientConfig c = IMClientConfig.fromJson(json("""
                {"casdoor-endpoint":"https://casdoor.example","client-id":"cid","client-secret":"csecret",
                 "username":"svc-im-client","password":"pw","timeout-seconds":15}"""), null);
        assertEquals("https://casdoor.example", c.casdoorEndpoint());
        assertEquals("cid", c.clientId());
        assertEquals("csecret", c.clientSecret());
        assertEquals("svc-im-client", c.username());
        assertEquals("pw", c.password());
        assertEquals(Duration.ofSeconds(15), c.timeout());
    }

    @Test
    void casdoorClientFromTheAuthRow() throws Exception {
        IMClientConfig c = IMClientConfig.fromJson(json("""
                {"username":"svc-im-client","password":"pw"}"""), json("""
                {"casdoor-endpoint":"https://casdoor.example","org-name":"vhp","app-name":"im","client-id":"cid",
                 "client-secret":"csecret","username":"not-this-one","password":"nor-this"}"""));
        assertEquals("https://casdoor.example", c.casdoorEndpoint());
        assertEquals("cid", c.clientId());
        assertEquals("svc-im-client", c.username());
        assertEquals("pw", c.password());
        assertEquals(Duration.ofSeconds(60), c.timeout());
    }

    @Test
    void serviceUserIsNeverTakenFromTheAuthRow() throws Exception {
        IMClientConfig c = IMClientConfig.fromJson(json("{}"), json("""
                {"casdoor-endpoint":"https://casdoor.example","client-id":"cid","client-secret":"csecret",
                 "username":"not-this-one","password":"nor-this"}"""));
        assertNull(c.username());
        assertNull(c.password());
    }

    @Test
    void oldKeycloakRowSaysWhatIsMissing() throws Exception {
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> IMClientConfig.fromJson(json("""
                {"auth-server-url":"https://keycloak.example/auth","realm":"endeavour","username":"u","password":"p"}"""), null));
        assertTrue(e.getMessage().contains("casdoor-endpoint, client-id and client-secret"), e.getMessage());
        assertTrue(e.getMessage().contains("Keycloak settings"), e.getMessage());
    }

    @Test
    void usernameWithoutPassword() {
        assertThrows(IllegalStateException.class, () -> IMClientConfig.fromJson(json("""
                {"casdoor-endpoint":"https://casdoor.example","client-id":"cid","client-secret":"csecret","username":"u"}"""), null));
    }

    @Test
    void toStringHidesTheSecrets() throws Exception {
        String s = IMClientConfig.fromJson(json("""
                {"casdoor-endpoint":"https://casdoor.example","client-id":"cid","client-secret":"csecret",
                 "username":"svc-im-client","password":"pw"}"""), null).toString();
        assertFalse(s.contains("csecret"), s);
        assertFalse(s.contains("pw"), s);
        assertTrue(s.contains("password as svc-im-client"), s);
    }
}
