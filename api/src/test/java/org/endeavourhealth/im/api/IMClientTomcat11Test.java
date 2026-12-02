package org.endeavourhealth.im.api;

import org.endeavourhealth.im.client.IMClient;
import org.endeavourhealth.im.client.auth.ServiceTokenProvider;
import org.endeavourhealth.im.dal.TestConnectionPools;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The ported IMClient (../client) against this webapp on embedded Tomcat 11, with the real web.xml, PathRoleFilter
 * and the test valve, without a database: the token reaches the valve, and only {@code vhp_im_client} gets through
 * to the /client servlet. {@link IMClientMySql84IntegrationTest} checks the answers against MySQL 8.4.
 */
class IMClientTomcat11Test {

    @BeforeAll
    static void start() throws Exception {
        EmbeddedServer.base();
        TestConnectionPools.clear();
    }

    @AfterEach
    void reset() {
        IMClient.setImUrl(null);
        IMClient.setTokenProvider(null);
    }

    /** A token the test valve reads as {@code Bearer test:<user>:<roles>}. */
    static ServiceTokenProvider token(String user, String roles, AtomicInteger invalidations) {
        return new ServiceTokenProvider() {
            @Override
            public String getAccessToken() {
                return "test:" + user + ":" + roles;
            }

            @Override
            public void invalidate() {
                invalidations.incrementAndGet();
            }
        };
    }

    private static void use(ServiceTokenProvider tokens) throws Exception {
        IMClient.setImUrl(EmbeddedServer.base());
        IMClient.setTokenProvider(tokens);
    }

    @Test
    void withoutTheClientRoleIsForbidden() throws Exception {
        AtomicInteger invalidations = new AtomicInteger();
        use(token("svc-queuereader", "vhp_service,vhp_im_api,vhp_im_management", invalidations));
        IOException e = assertThrows(IOException.class, () -> IMClient.getConceptIdForSchemeCode("READ2", "G30.."));
        assertTrue(e.getMessage().contains("403"), e.getMessage());
        assertEquals(0, invalidations.get(), "a 403 is not retried");
    }

    @Test
    void anInvalidTokenIs401AndRetriedOnce() throws Exception {
        AtomicInteger invalidations = new AtomicInteger();
        use(new ServiceTokenProvider() {
            @Override
            public String getAccessToken() {
                return "not-a-test-token";
            }

            @Override
            public void invalidate() {
                invalidations.incrementAndGet();
            }
        });
        IOException e = assertThrows(IOException.class, () -> IMClient.getConceptDbidForSchemeCode("SNOMED", "1"));
        assertTrue(e.getMessage().contains("401"), e.getMessage());
        assertEquals(1, invalidations.get());
    }

    @Test
    void theClientRoleReachesTheEndpoint() throws Exception {
        use(token("svc-queuereader", "vhp_im_client", new AtomicInteger()));
        // no database here, so the DAL fails; what matters is that the call got past the valve and PathRoleFilter
        IOException e = assertThrows(IOException.class, () -> IMClient.isSchemeCodeInVSet("SNOMED", "22298006", "VSET_MI"));
        assertFalse(e.getMessage().contains("HTTP Status 401"), e.getMessage());
        assertFalse(e.getMessage().contains("HTTP Status 403"), e.getMessage());
        assertFalse(e.getMessage().contains("HTTP Status 404"), e.getMessage());
    }
}
