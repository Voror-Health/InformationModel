package org.endeavourhealth.im.api;

import org.endeavourhealth.im.dal.TestConnectionPools;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.endeavourhealth.im.api.EmbeddedServer.request;
import static org.endeavourhealth.im.api.EmbeddedServer.send;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Deploys the webapp (real web.xml and META-INF/context.xml) on an embedded Tomcat 11 and calls it over HTTP.
 *
 * <p>Checks routing of the four servlets, the Casdoor valve (stand-in) and PathRoleFilter role rules, and that
 * every endpoint is reached. There is no IM database here, so endpoints that need it answer 500 once they get that
 * far; {@code MySql84IntegrationTest} runs them against a real MySQL 8.4.</p>
 */
@Timeout(120)
class Tomcat11SmokeTest {

    private static final String API = "vhp_im_api";
    private static final String MANAGEMENT = "vhp_im_management";
    private static final String CLIENT = "vhp_im_client";

    @BeforeAll
    static void start() throws Exception {
        EmbeddedServer.base();
        TestConnectionPools.clear();
    }

    private static HttpResponse<String> get(String path, String user, String roles) throws Exception {
        return send(request(path, user, roles).GET().build());
    }

    // ----- authentication (valve) -----

    @ParameterizedTest
    @CsvSource({
            "/api/Common/CodeScheme",
            "/management/status",
            "/client/Concept/Id?scheme=SNOMED&code=1",
    })
    void protectedServletsNeedAUser(String path) throws Exception {
        assertEquals(401, get(path, null, null).statusCode());
    }

    @Test
    void publicServletNeedsNoUser() throws Exception {
        // reaches the endpoint (no DB, so the stream fails); what matters is that no auth was asked for
        HttpResponse<String> r = get("/public/DbidMap?start=0", null, null);
        assertNotEquals(401, r.statusCode());
        assertNotEquals(403, r.statusCode());
        assertNotEquals(404, r.statusCode());
    }

    // ----- roles: one per servlet, as the Keycloak security-constraints had -----

    @ParameterizedTest
    @CsvSource({
            // path,                                       roles,                    expected
            "/api/cache/list,                              vhp_im_management,        403",
            "/api/cache/list,                              vhp_im_client,            403",
            "/api/cache/list,                              vhp_service,              403",
            "/api/cache/list,                              vhp_im_api,               200",
            "/management/status,                           vhp_im_api,               403",
            "/management/status,                           vhp_im_client,            403",
            "/management/status,                           vhp_service,              403",
            "/management/status,                           vhp_im_management,        200",
            "/client/Concept/Code?dbid=1,                  vhp_im_api,               403",
            "/client/Concept/Code?dbid=1,                  vhp_im_management,        403",
            "/client/Concept/Code?dbid=1,                  vhp_service,              403",
    })
    void eachServletRequiresItsOwnRole(String path, String roles, int expected) throws Exception {
        HttpResponse<String> r = get(path, "someone", roles);
        assertEquals(expected, r.statusCode(), r.body());
    }

    @Test
    void anyOneOfSeveralRolesIsEnough() throws Exception {
        assertEquals(200, get("/management/status", "svc", "vhp_service,vhp_im_management").statusCode());
    }

    @Test
    void managementStatusIsPlainText() throws Exception {
        HttpResponse<String> r = get("/management/status", "admin", MANAGEMENT);
        assertEquals(200, r.statusCode());
        assertEquals("Running", r.body());
        assertTrue(r.headers().firstValue("Content-Type").orElse("").startsWith("text/plain"));
    }

    @Test
    void cacheEndpointsFromCommonApiArePorted() throws Exception {
        HttpResponse<String> list = get("/api/cache/list", "admin", API);
        assertEquals(200, list.statusCode());
        HttpResponse<String> clear = send(request("/api/cache/clear", "admin", API).DELETE().build());
        assertEquals(200, clear.statusCode());
        assertEquals("OK", clear.body());
    }

    @Test
    void configEndpointIsReached() throws Exception {
        // no config DB: null config row -> 204, as the original returned for a missing row
        HttpResponse<String> r = get("/api/config/appMenu", "admin", API);
        assertTrue(r.statusCode() == 204 || r.statusCode() == 200, "status " + r.statusCode());
    }

    // ----- every endpoint is routed (reaches the DAL: 500 because there is no DB, never 404/405/415) -----

    @ParameterizedTest
    @CsvSource({
            "/api/Common/CodeScheme,                                     vhp_im_api",
            "/api/Common/Concept/Search?term=abc,                        vhp_im_api",
            "/api/Common/Concept/SN_1/Related,                           vhp_im_api",
            "/api/Common/Concept/SN_1/Related/Reverse,                   vhp_im_api",
            "/management/documents,                                      vhp_im_management",
            "/management/documents/InformationModel/dm/core/drafts,      vhp_im_management",
            "/client/Concept/Id?scheme=SNOMED&code=1,                    vhp_im_client",
            "/client/Concept/Core/Code?scheme=READ2&code=1,              vhp_im_client",
            "/client/Term/Code?scheme=X&context=Y&term=Z,                vhp_im_client",
            "/client/Concept?scheme=SNOMED&code=1,                       vhp_im_client",
            "/client/Concept/Core?scheme=READ2&code=1,                   vhp_im_client",
            "/client/Concept/Code?dbid=1,                                vhp_im_client",
            "/client/Term?type=X&term=Y,                                 vhp_im_client",
            "/client/Term/Core?type=X&term=Y,                            vhp_im_client",
            "/client/ValueSet?scheme=SNOMED&code=1&valueset=V,           vhp_im_client",
    })
    void getEndpointsAreRouted(String path, String roles) throws Exception {
        HttpResponse<String> r = get(path, "someone", roles);
        assertEquals(500, r.statusCode(), r.body());
    }

    @Test
    void mappingPostIsRouted() throws Exception {
        HttpRequest req = request("/client/Mapping", "svc", CLIENT)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"MapColumnRequest\":{\"Provider\":\"CM_Org_Barts\"}}"))
                .build();
        HttpResponse<String> r = send(req);
        assertEquals(500, r.statusCode(), r.body());
    }

    @Test
    void jsonEndpointErrorsAreMappedToServerExceptionJson() throws Exception {
        // an exception from the DAL goes through BaseExceptionMapper: 500 + {"message":"Server error <uuid>"},
        // never the exception text
        HttpResponse<String> e = get("/api/Common/CodeScheme", "svc", API);
        assertEquals(500, e.statusCode());
        assertTrue(e.body().matches("\\{\"message\":\"Server error [0-9a-f-]{36}\"}"), e.body());
    }

    @Test
    void textEndpointErrorsAreA500WithoutBody() throws Exception {
        // Unchanged quirk of the original: BaseExceptionMapper attaches a JSON ServerException, but the client and
        // management endpoints @Produces(text/plain), so Jersey (2 and 3 alike) can't write it and answers a bare
        // 500 - even where the mapped status was 404 (bad @QueryParam). IMClient treats any non-200 as an error.
        HttpResponse<String> r = get("/client/Concept/Code?dbid=notanumber", "svc", CLIENT);
        assertEquals(500, r.statusCode());
        assertFalse(r.body().contains("NumberFormat"), r.body());
    }

    @Test
    void unknownPathsAre404() throws Exception {
        assertEquals(404, get("/client/NoSuchThing", "svc", CLIENT).statusCode());
    }
}
