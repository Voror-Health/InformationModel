package org.endeavourhealth.im.api;

import org.endeavourhealth.im.client.IMClient;
import org.endeavourhealth.im.dal.TestConnectionPools;
import org.endeavourhealth.im.models.mapping.MapColumnRequest;
import org.endeavourhealth.im.models.mapping.MapColumnValueRequest;
import org.endeavourhealth.im.models.mapping.MapResponse;
import org.endeavourhealth.im.models.mapping.MapValueRequest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIf;

import java.io.IOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Every IMClient method against this webapp on embedded Tomcat 11 and MySQL 8.4: the contract between the ported
 * client and the ported API (the same data and answers as {@link MySql84IntegrationTest}'s /client tests, which
 * call the endpoints by hand).
 *
 * <p>Opt-in like {@link MySql84IntegrationTest} ({@code -Dim.test.mysql.url=...}); it reloads the reconstructed
 * schema and test data in that database first.</p>
 */
@EnabledIf("org.endeavourhealth.im.api.MySql84IntegrationTest#configured")
@Timeout(120)
class IMClientMySql84IntegrationTest {

    @BeforeAll
    static void setUp() throws Exception {
        MySql84IntegrationTest.setUp();
        IMClient.setImUrl(EmbeddedServer.base());
        IMClient.setTokenProvider(IMClientTomcat11Test.token("svc-queuereader", "vhp_service,vhp_im_client", new AtomicInteger()));
    }

    @AfterAll
    static void tearDown() {
        IMClient.setImUrl(null);
        IMClient.setTokenProvider(null);
        TestConnectionPools.clear();
    }

    private static String sql(String query, String param) throws Exception {
        try (Connection c = DriverManager.getConnection(System.getProperty("im.test.mysql.url"),
                System.getProperty("im.test.mysql.username"), password());
             PreparedStatement s = c.prepareStatement(query)) {
            s.setString(1, param);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    private static String password() {
        String p = System.getProperty("im.test.mysql.password");
        return p == null || p.startsWith("${") ? "" : p;
    }

    @Test
    void codes() throws Exception {
        assertEquals("R2_G30..", IMClient.getConceptIdForSchemeCode("READ2", "G30.."));
        assertNull(IMClient.getConceptIdForSchemeCode("READ2", "nope"));
        assertEquals("22298006", IMClient.getMappedCoreCodeForSchemeCode("READ2", "G30.."));
        assertEquals("22298006", IMClient.getMappedCoreCodeForSchemeCode("READ2", "G30..", true));
    }

    @Test
    void dbids() throws Exception {
        assertEquals(6, IMClient.getConceptDbidForSchemeCode("SNOMED", "22298006"));
        assertEquals(6, IMClient.getMappedCoreConceptDbidForSchemeCode("READ2", "G30.."));
        assertEquals("22298006", IMClient.getCodeForConceptDbid(6));
        assertEquals("", IMClient.getCodeForConceptDbid(999999));
        assertEquals(6, IMClient.getConceptDbidForTypeTerm("CM_TermType1", "heart attack"));
        assertNull(IMClient.getMappedCoreConceptDbidForTypeTerm("CM_TermType1", "heart attack"));
    }

    @Test
    void autoCreate() throws Exception {
        Integer created = IMClient.getConceptDbidForSchemeCode("READ2", "XYZ99", "New read code & more", true);
        assertNotNull(created);
        assertEquals(created, IMClient.getConceptDbidForSchemeCode("READ2", "XYZ99", "New read code & more", true));
        assertEquals("New read code & more", sql("SELECT name FROM concept WHERE id = ?", "R2_XYZ99"));

        Integer term = IMClient.getConceptDbidForTypeTerm("CM_TermType1", "pain + swelling", true);
        assertNotNull(term);
        assertEquals(String.valueOf(term), sql("SELECT target FROM concept_term_map WHERE term = ?", "pain + swelling"));
    }

    @Test
    void codeForTypeTermSendsTheTermIntact() throws Exception {
        assertEquals("22298006", IMClient.getCodeForTypeTerm("CM_DiscoveryCode", "TT1", "heart attack"));

        // the code is derived from the term on the server, so any change to the term in transit would show
        String term = "SARS-CoV-2 RNA + 50% & <detected>?";
        String code = IMClient.getCodeForTypeTerm("CM_DiscoveryCode", "TT1", term, true);
        assertEquals(sql("SELECT LEFT(TO_BASE64(UNHEX(SHA2(?, 256))), 17)", term), code);
    }

    @Test
    void valueSet() throws Exception {
        assertTrue(IMClient.isSchemeCodeInVSet("SNOMED", "22298006", "VSET_MI"));
        assertFalse(IMClient.isSchemeCodeInVSet("SNOMED", "57054005", "VSET_MI"));
    }

    @Test
    void mapping() throws Exception {
        MapResponse column = IMClient.getMapProperty(new MapColumnRequest()
                .setProvider("CM_Org_Barts").setSystem("CM_Sys_Cerner")
                .setSchema("CDS").setTable("emergency").setColumn("department_type"));
        assertEquals("/CDS/EMGCY/DPT_TYP", column.getNode().getNode());
        assertEquals("DM_aAndEDepartmentType", column.getConcept().getIri());
        assertEquals(11, column.getConcept().getDbid());

        MapColumnValueRequest value = new MapColumnValueRequest()
                .setProvider("CM_Org_Barts").setSystem("CM_Sys_Cerner")
                .setSchema("CDS").setTable("emergency").setColumn("department_type")
                .setValue(new MapValueRequest().setCode("02").setScheme("CM_DiscoveryCode"));
        MapResponse first = IMClient.getMapPropertyValue(value);
        MapResponse second = IMClient.getMapPropertyValue(value);
        assertTrue(first.getWasCreated());
        assertFalse(second.getWasCreated());
        assertEquals(first.getConcept().getDbid(), second.getConcept().getDbid());

        IOException e = assertThrows(IOException.class, () -> IMClient.getMapPropertyValue(new MapColumnValueRequest()
                .setProvider("CM_Org_Barts").setColumn("nope").setValue(new MapValueRequest().setCode("x"))));
        assertTrue(e.getMessage().startsWith("{\"message\":\"Server error "), e.getMessage());
    }
}
