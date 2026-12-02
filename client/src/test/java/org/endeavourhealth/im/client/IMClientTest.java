package org.endeavourhealth.im.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.endeavourhealth.im.client.auth.ServiceTokenProvider;
import org.endeavourhealth.im.models.mapping.MapColumnRequest;
import org.endeavourhealth.im.models.mapping.MapColumnValueRequest;
import org.endeavourhealth.im.models.mapping.MapResponse;
import org.endeavourhealth.im.models.mapping.MapValueRequest;
import org.endeavourhealth.common.config.ConfigManager;
import org.endeavourhealth.common.config.ConfigManagerException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * IMClient against a stub IM API: the paths, query parameters, headers and bodies it sends, and how it reads the
 * replies (the same as the original's JAX-RS {@code readEntity} calls).
 */
class IMClientTest {

    private static final String CONTEXT = "/vhp-information-model";
    private static final ObjectMapper JSON = new ObjectMapper();

    private StubServer server;
    private final AtomicInteger tokensIssued = new AtomicInteger();
    private final AtomicInteger invalidations = new AtomicInteger();

    /**
     * IMClient's MetricsHelper wants ConfigManager to know the app_id, as in every application that uses IMClient.
     * Surefire points CONFIG_JDBC_URL at a closed port, so the data access layer fails to start; the app_id is set
     * before that, and MetricsHelper then runs without a metrics config row.
     */
    @BeforeAll
    static void appId() {
        if (ConfigManager.getAppId() == null) {
            try {
                ConfigManager.Initialize("im-client-test");
            } catch (ConfigManagerException expected) {
                // no config DB in unit tests
            }
        }
        assertEquals("im-client-test", ConfigManager.getAppId());
    }

    @BeforeEach
    void setUp() throws Exception {
        server = new StubServer();
        IMClient.setImUrl(server.url(CONTEXT));
        IMClient.setTokenProvider(new ServiceTokenProvider() {
            private String token;

            @Override
            public synchronized String getAccessToken() {
                if (token == null)
                    token = "token-" + tokensIssued.incrementAndGet();
                return token;
            }

            @Override
            public synchronized void invalidate() {
                invalidations.incrementAndGet();
                token = null;
            }
        });
    }

    @AfterEach
    void tearDown() {
        IMClient.setImUrl(null);
        IMClient.setTokenProvider(null);
        server.close();
    }

    private static Map<String, String> query(StubServer.Recorded r) {
        Map<String, String> params = new TreeMap<>();
        if (r.rawQuery() == null)
            return params;
        for (String pair : r.rawQuery().split("&")) {
            String[] kv = pair.split("=", 2);
            params.put(kv[0], URLDecoder.decode(kv[1], StandardCharsets.UTF_8));
        }
        return params;
    }

    private void text(String path, String body) {
        server.reply(CONTEXT + path, 200, "text/plain", body);
    }

    // ===================== V1 / codes =====================

    @Test
    void conceptIdForSchemeCode() throws Exception {
        text("/client/Concept/Id", "R2_G30..");
        assertEquals("R2_G30..", IMClient.getConceptIdForSchemeCode("READ2", "G30.."));

        StubServer.Recorded r = server.last();
        assertEquals("GET", r.method());
        assertEquals(CONTEXT + "/client/Concept/Id", r.rawPath());
        assertEquals(Map.of("scheme", "READ2", "code", "G30.."), query(r));
        assertEquals("Bearer token-1", r.header("Authorization"));
    }

    @Test
    void emptyBodyMeansNotFound() throws Exception {
        // the API answers 200 with an empty body when there is no match
        assertNull(IMClient.getConceptIdForSchemeCode("READ2", "nope"));
        assertNull(IMClient.getMappedCoreCodeForSchemeCode("READ2", "nope"));
        assertNull(IMClient.getCodeForTypeTerm("CM_DiscoveryCode", "TT1", "nope"));
        assertNull(IMClient.getConceptDbidForSchemeCode("READ2", "nope"));
        assertNull(IMClient.getMappedCoreConceptDbidForSchemeCode("READ2", "nope"));
        assertNull(IMClient.getConceptDbidForTypeTerm("CM_TermType1", "nope"));
        assertNull(IMClient.getMappedCoreConceptDbidForTypeTerm("CM_TermType1", "nope"));
        assertNull(IMClient.isSchemeCodeInVSet("SNOMED", "1", "VSET_MI"));
        assertNull(IMClient.getMapProperty(new MapColumnRequest()));
        // as the original: readEntity(String.class) without the isEmpty() check
        assertEquals("", IMClient.getCodeForConceptDbid(999999));
    }

    @Test
    void mappedCoreCodeSendsSnomedOnly() throws Exception {
        text("/client/Concept/Core/Code", "22298006");
        assertEquals("22298006", IMClient.getMappedCoreCodeForSchemeCode("READ2", "G30.."));
        assertEquals(Map.of("scheme", "READ2", "code", "G30..", "snomedOnly", "false"), query(server.last()));

        text("/client/Concept/Core/Code", "22298006");
        assertEquals("22298006", IMClient.getMappedCoreCodeForSchemeCode("READ2", "G30..", true));
        assertEquals("true", query(server.last()).get("snomedOnly"));
    }

    @Test
    void codeForTypeTermEncodesTheTerm() throws Exception {
        text("/client/Term/Code", "abc");
        String term = "SARS-CoV-2 RNA DETECTED + 50% & more/less?=#";
        assertEquals("abc", IMClient.getCodeForTypeTerm("CM_DiscoveryCode", "TT1", term, true));

        StubServer.Recorded r = server.last();
        assertEquals(Map.of("scheme", "CM_DiscoveryCode", "context", "TT1", "term", term, "autoCreate", "true"), query(r));
        // as Jersey's QUERY_PARAM_SPACE_ENCODED: space is %20, never '+'
        assertTrue(r.rawQuery().contains("SARS-CoV-2%20RNA%20DETECTED%20%2B%2050%25%20%26%20more%2Fless%3F%3D%23"), r.rawQuery());
    }

    // ===================== V2 / dbids =====================

    @Test
    void conceptDbidForSchemeCode() throws Exception {
        text("/client/Concept", "6");
        assertEquals(6, IMClient.getConceptDbidForSchemeCode("SNOMED", "22298006"));
        // the term is null: not sent at all
        assertEquals(Map.of("scheme", "SNOMED", "code", "22298006", "autoCreate", "false"), query(server.last()));

        text("/client/Concept", "7");
        assertEquals(7, IMClient.getConceptDbidForSchemeCode("READ2", "XYZ12", "New read code", true));
        assertEquals(Map.of("scheme", "READ2", "code", "XYZ12", "autoCreate", "true", "term", "New read code"), query(server.last()));
    }

    @Test
    void otherDbidLookups() throws Exception {
        text("/client/Concept/Core", "6");
        assertEquals(6, IMClient.getMappedCoreConceptDbidForSchemeCode("READ2", "G30.."));
        assertEquals(Map.of("scheme", "READ2", "code", "G30.."), query(server.last()));

        text("/client/Concept/Code", "22298006");
        assertEquals("22298006", IMClient.getCodeForConceptDbid(6));
        assertEquals(Map.of("dbid", "6"), query(server.last()));

        text("/client/Term", "8");
        assertEquals(8, IMClient.getConceptDbidForTypeTerm("CM_TermType1", "heart attack"));
        assertEquals(Map.of("type", "CM_TermType1", "term", "heart attack", "autoCreate", "false"), query(server.last()));

        text("/client/Term", "9");
        assertEquals(9, IMClient.getConceptDbidForTypeTerm("CM_TermType1", "chest pain", true));
        assertEquals("true", query(server.last()).get("autoCreate"));

        text("/client/Term/Core", "10");
        assertEquals(10, IMClient.getMappedCoreConceptDbidForTypeTerm("CM_TermType1", "heart attack"));
        assertEquals(Map.of("type", "CM_TermType1", "term", "heart attack"), query(server.last()));
    }

    @Test
    void valueSet() throws Exception {
        text("/client/ValueSet", "true");
        assertEquals(Boolean.TRUE, IMClient.isSchemeCodeInVSet("SNOMED", "22298006", "VSET_MI"));
        assertEquals(Map.of("scheme", "SNOMED", "code", "22298006", "valueset", "VSET_MI"), query(server.last()));

        text("/client/ValueSet", "false");
        assertEquals(Boolean.FALSE, IMClient.isSchemeCodeInVSet("SNOMED", "57054005", "VSET_MI"));
    }

    // ===================== mapping =====================

    @Test
    void mapPropertyPostsTheRequestAsJson() throws Exception {
        server.reply(CONTEXT + "/client/Mapping", 200, "application/json",
                "{\"node\":{\"node\":\"/CDS/EMGCY/DPT_TYP\"},\"concept\":{\"iri\":\"DM_aAndEDepartmentType\",\"dbid\":11},\"wasCreated\":false}");
        MapResponse response = IMClient.getMapProperty(new MapColumnRequest()
                .setProvider("CM_Org_Barts").setSystem("CM_Sys_Cerner")
                .setSchema("CDS").setTable("emergency").setColumn("department_type"));
        assertEquals("/CDS/EMGCY/DPT_TYP", response.getNode().getNode());
        assertEquals("DM_aAndEDepartmentType", response.getConcept().getIri());
        assertEquals(11, response.getConcept().getDbid());

        StubServer.Recorded r = server.last();
        assertEquals("POST", r.method());
        assertEquals(CONTEXT + "/client/Mapping", r.rawPath());
        assertTrue(r.header("Content-Type").startsWith("application/json"), r.header("Content-Type"));
        JsonNode body = JSON.readTree(r.body());
        assertEquals("emergency", body.get("MapColumnRequest").get("Table").asText());
        assertTrue(body.get("MapColumnValueRequest").isNull());
    }

    @Test
    void mapPropertyValue() throws Exception {
        server.reply(CONTEXT + "/client/Mapping", 200, "application/json",
                "{\"valueNode\":{\"id\":5,\"codeScheme\":\"CM_DiscoveryCode\"},\"concept\":{\"iri\":\"CM_x\",\"dbid\":12},\"wasCreated\":true}");
        MapResponse response = IMClient.getMapPropertyValue(new MapColumnValueRequest()
                .setProvider("CM_Org_Barts").setSystem("CM_Sys_Cerner")
                .setSchema("CDS").setTable("emergency").setColumn("department_type")
                .setValue(new MapValueRequest().setScheme("CM_DiscoveryCode").setCode("01")));
        assertTrue(response.getWasCreated());
        assertEquals(12, response.getConcept().getDbid());
        assertEquals("01", JSON.readTree(server.last().body()).get("MapColumnValueRequest").get("Value").get("Value").asText());
    }

    // ===================== errors, auth, URL =====================

    @Test
    void errorStatusThrowsTheBody() {
        server.reply(CONTEXT + "/client/Concept", 500, "text/plain", "Scheme [NOPE] not found");
        IOException e = assertThrows(IOException.class, () -> IMClient.getConceptDbidForSchemeCode("NOPE", "1"));
        assertEquals("Scheme [NOPE] not found", e.getMessage());

        server.reply(CONTEXT + "/client/Concept/Id", 403, "text/plain", "");
        e = assertThrows(IOException.class, () -> IMClient.getConceptIdForSchemeCode("READ2", "1"));
        assertTrue(e.getMessage().startsWith("HTTP 403 from http://127.0.0.1:"), e.getMessage());
    }

    @Test
    void a401GetsANewTokenAndRetriesOnce() throws Exception {
        server.reply(CONTEXT + "/client/Concept/Id", 401, "text/plain", "")
              .reply(CONTEXT + "/client/Concept/Id", 200, "text/plain", "R2_G30..");
        assertEquals("R2_G30..", IMClient.getConceptIdForSchemeCode("READ2", "G30.."));
        assertEquals(1, invalidations.get());
        assertEquals(List.of("Bearer token-1", "Bearer token-2"),
                server.requests().stream().map(r -> r.header("Authorization")).toList());

        // a second 401 in a row is reported, not retried again
        server.reply(CONTEXT + "/client/Concept/Id", 401, "text/plain", "Missing or invalid Authorization header")
              .reply(CONTEXT + "/client/Concept/Id", 401, "text/plain", "Missing or invalid Authorization header");
        IOException e = assertThrows(IOException.class, () -> IMClient.getConceptIdForSchemeCode("READ2", "G30.."));
        assertEquals("Missing or invalid Authorization header", e.getMessage());
        assertEquals(4, server.requests().size());
    }

    @Test
    void trailingSlashOnTheUrl() throws Exception {
        IMClient.setImUrl(server.url(CONTEXT + "/"));
        text("/client/Concept", "6");
        assertEquals(6, IMClient.getConceptDbidForSchemeCode("SNOMED", "22298006"));
        assertEquals(CONTEXT + "/client/Concept", server.last().rawPath());
    }
}
