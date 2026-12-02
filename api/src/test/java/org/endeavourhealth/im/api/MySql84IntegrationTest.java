package org.endeavourhealth.im.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.endeavourhealth.im.api.protectedendpoints.ManagementEndpoint;
import org.endeavourhealth.im.dal.TestConnectionPools;
import org.endeavourhealth.im.models.mapping.MapColumnRequest;
import org.endeavourhealth.im.models.mapping.MapColumnValueRequest;
import org.endeavourhealth.im.models.mapping.MapRequest;
import org.endeavourhealth.im.models.mapping.MapResponse;
import org.endeavourhealth.im.models.mapping.MapValueRequest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIf;

import java.io.InputStream;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.endeavourhealth.im.api.EmbeddedServer.request;
import static org.endeavourhealth.im.api.EmbeddedServer.send;
import static org.endeavourhealth.im.api.EmbeddedServer.sendForBytes;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Every endpoint, over HTTP on the embedded Tomcat 11, against a real MySQL 8.4 database.
 *
 * <p>Runs only when {@code -Dim.test.mysql.url=jdbc:mysql://host:port/db?...} is given (plus
 * {@code im.test.mysql.username} / {@code .password}). <b>It drops and recreates the IM tables in that database</b>
 * (src/test/resources/mysql/im-schema-reconstructed.sql) - only point it at a throwaway database. The schema is
 * reconstructed from the DAL (the live DDL isn't in the source), so this proves the SQL runs on MySQL 8.4 with its
 * default strict sql_mode and the Jersey 3 serialisation, not that the live schema matches.</p>
 */
@EnabledIf("configured")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@Timeout(120)
class MySql84IntegrationTest {

    private static final String API = "vhp_im_api";
    private static final String MANAGEMENT = "vhp_im_management";
    private static final String CLIENT = "vhp_im_client";
    private static final ObjectMapper JSON = new ObjectMapper();

    static boolean configured() {
        String url = System.getProperty("im.test.mysql.url");
        return url != null && url.startsWith("jdbc:mysql:");
    }

    private static String prop(String name) {
        String v = System.getProperty(name);
        return v == null || v.startsWith("${") ? "" : v;
    }

    private static Connection db() throws Exception {
        return DriverManager.getConnection(prop("im.test.mysql.url"), prop("im.test.mysql.username"), prop("im.test.mysql.password"));
    }

    @BeforeAll
    static void setUp() throws Exception {
        String ddl;
        try (InputStream in = MySql84IntegrationTest.class.getResourceAsStream("/mysql/im-schema-reconstructed.sql")) {
            ddl = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        try (Connection c = db(); Statement s = c.createStatement()) {
            try (ResultSet rs = s.executeQuery("SELECT VERSION()")) {
                rs.next();
                assertTrue(rs.getString(1).startsWith("8.4"), "expected MySQL 8.4, got " + rs.getString(1));
            }
            for (String sql : ddl.replaceAll("(?m)^--.*$", "").split(";")) {
                if (!sql.isBlank())
                    s.execute(sql);
            }
        }

        // the app's own pool (Hikari + the database config row), as StartupConfig/ConfigManager would build it
        ObjectNode config = JSON.createObjectNode()
                .put("url", prop("im.test.mysql.url"))
                .put("username", prop("im.test.mysql.username"))
                .put("password", prop("im.test.mysql.password"));
        TestConnectionPools.use(config);
        EmbeddedServer.base();
    }

    @AfterAll
    static void tearDown() {
        TestConnectionPools.clear();
    }

    private static HttpResponse<String> get(String path, String roles) throws Exception {
        return send(request(path, "it-user", roles).GET().build());
    }

    private static String q(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    /**
     * The endpoints return {@code Response.ok().entity(null)} when nothing is found: Jersey (2 and 3) sends 200 with an
     * empty body, which IMClient reads as null ({@code result.isEmpty() ? null : result}).
     */
    private static void assertNoValue(HttpResponse<String> r) {
        assertEquals(200, r.statusCode(), r.body());
        assertEquals("", r.body());
    }

    private static int useCount(String id) throws Exception {
        try (Connection c = db(); PreparedStatement s = c.prepareStatement("SELECT use_count FROM concept WHERE id = ?")) {
            s.setString(1, id);
            try (ResultSet rs = s.executeQuery()) {
                assertTrue(rs.next(), id);
                return rs.getInt(1);
            }
        }
    }

    private static JsonNode row(String sql, Object... params) throws Exception {
        try (Connection c = db(); PreparedStatement s = c.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++)
                s.setObject(i + 1, params[i]);
            try (ResultSet rs = s.executeQuery()) {
                if (!rs.next())
                    return null;
                ObjectNode n = JSON.createObjectNode();
                for (int i = 1; i <= rs.getMetaData().getColumnCount(); i++)
                    n.put(rs.getMetaData().getColumnLabel(i), rs.getString(i));
                return n;
            }
        }
    }

    // ===================== /client (IMClient) =====================

    @Test
    @Order(1)
    void conceptIdForSchemeCodeTicksUseCount() throws Exception {
        int before = useCount("R2_G30..");
        HttpResponse<String> r = get("/client/Concept/Id?scheme=READ2&code=" + q("G30.."), CLIENT);
        assertEquals(200, r.statusCode(), r.body());
        assertEquals("R2_G30..", r.body());
        assertEquals(before + 1, useCount("R2_G30.."));

        assertNoValue(get("/client/Concept/Id?scheme=READ2&code=nope", CLIENT));
    }

    @Test
    @Order(2)
    void mappedCoreCode() throws Exception {
        assertEquals("22298006", get("/client/Concept/Core/Code?scheme=READ2&code=" + q("G30.."), CLIENT).body());
        assertEquals("22298006", get("/client/Concept/Core/Code?scheme=READ2&code=" + q("G30..") + "&snomedOnly=true", CLIENT).body());
    }

    @Test
    @Order(3)
    void conceptDbidForSchemeCode() throws Exception {
        HttpResponse<String> r = get("/client/Concept?scheme=SNOMED&code=22298006", CLIENT);
        assertEquals(200, r.statusCode(), r.body());
        assertEquals("6", r.body());
        assertTrue(r.headers().firstValue("Content-Type").orElse("").startsWith("text/plain"));
    }

    @Test
    @Order(4)
    void conceptDbidAutoCreatesADraft() throws Exception {
        HttpResponse<String> r = get("/client/Concept?scheme=READ2&code=XYZ12&autoCreate=true&term=" + q("New read code"), CLIENT);
        assertEquals(200, r.statusCode(), r.body());
        JsonNode c = row("SELECT dbid, id, name, draft, scheme, document FROM concept WHERE id = 'R2_XYZ12'");
        assertNotNull(c);
        assertEquals(r.body(), c.get("dbid").asText());
        assertEquals("New read code", c.get("name").asText());
        assertEquals("1", c.get("draft").asText());
        assertEquals("7", c.get("scheme").asText());
        assertEquals("1", row("SELECT draft FROM document WHERE dbid = 1").get("draft").asText());

        // again: found, not created twice
        assertEquals(r.body(), get("/client/Concept?scheme=READ2&code=XYZ12&autoCreate=true&term=" + q("New read code"), CLIENT).body());
    }

    @Test
    @Order(5)
    void mappedCoreConceptDbidAndCodeForDbid() throws Exception {
        assertEquals("6", get("/client/Concept/Core?scheme=READ2&code=" + q("G30.."), CLIENT).body());
        assertEquals("6", get("/client/Concept/Core?scheme=SNOMED&code=22298006", CLIENT).body());
        assertEquals("22298006", get("/client/Concept/Code?dbid=6", CLIENT).body());
        assertNoValue(get("/client/Concept/Code?dbid=999999", CLIENT));
    }

    @Test
    @Order(6)
    void typeTerm() throws Exception {
        assertEquals("6", get("/client/Term?type=CM_TermType1&term=" + q("heart attack"), CLIENT).body());
        // target 6 has no is_equivalent_to: no core concept
        assertNoValue(get("/client/Term/Core?type=CM_TermType1&term=" + q("heart attack"), CLIENT));

        HttpResponse<String> created = get("/client/Term?type=CM_TermType1&term=" + q("chest pain") + "&autoCreate=true", CLIENT);
        assertEquals(200, created.statusCode(), created.body());
        JsonNode map = row("SELECT target, draft FROM concept_term_map WHERE term = 'chest pain' AND type = 10");
        assertEquals(created.body(), map.get("target").asText());
        assertEquals("1", map.get("draft").asText());
    }

    @Test
    @Order(7)
    void codeForTypeTerm() throws Exception {
        assertEquals("22298006", get("/client/Term/Code?scheme=CM_DiscoveryCode&context=TT1&term=" + q("heart attack"), CLIENT).body());

        HttpResponse<String> r = get("/client/Term/Code?scheme=CM_DiscoveryCode&context=TT1&term=" + q("SARS-CoV-2 RNA DETECTED") + "&autoCreate=true", CLIENT);
        assertEquals(200, r.statusCode(), r.body());
        // documented in IMClientJDBCDAL: LEFT(TO_BASE64(UNHEX(SHA2(term, 256))), 17)
        JsonNode expected = row("SELECT LEFT(TO_BASE64(UNHEX(SHA2('SARS-CoV-2 RNA DETECTED', 256))), 17) AS code");
        assertEquals(expected.get("code").asText(), r.body());
        assertNotNull(row("SELECT dbid FROM concept WHERE id = ? AND draft = TRUE", "CM_" + r.body()));
    }

    @Test
    @Order(8)
    void valueSetMembership() throws Exception {
        assertEquals("true", get("/client/ValueSet?scheme=SNOMED&code=22298006&valueset=VSET_MI", CLIENT).body());
        assertEquals("false", get("/client/ValueSet?scheme=SNOMED&code=57054005&valueset=VSET_MI", CLIENT).body());
    }

    private static MapResponse postMapping(MapRequest body) throws Exception {
        HttpResponse<String> r = send(request("/client/Mapping", "it-user", CLIENT)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)))
                .build());
        assertEquals(200, r.statusCode(), r.body());
        return JSON.readValue(r.body(), MapResponse.class);
    }

    @Test
    @Order(9)
    void mappingColumnRequest() throws Exception {
        MapResponse r = postMapping(new MapRequest().setMapColumnRequest(new MapColumnRequest()
                .setProvider("CM_Org_Barts").setSystem("CM_Sys_Cerner")
                .setSchema("CDS").setTable("emergency").setColumn("department_type")));
        assertEquals("/CDS/EMGCY/DPT_TYP", r.getNode().getNode());
        assertEquals("DM_aAndEDepartmentType", r.getConcept().getIri());
        assertEquals(11, r.getConcept().getDbid());
    }

    @Test
    @Order(10)
    void mappingColumnValueRequestCreatesThenFinds() throws Exception {
        MapRequest req = new MapRequest().setMapColumnValueRequest(new MapColumnValueRequest()
                .setProvider("CM_Org_Barts").setSystem("CM_Sys_Cerner")
                .setSchema("CDS").setTable("emergency").setColumn("department_type")
                .setValue(new MapValueRequest().setCode("01").setScheme("CM_DiscoveryCode")));

        MapResponse first = postMapping(req);
        assertTrue(first.getWasCreated());
        // MappingLogic.getShortString of each context part, then the new dbid
        assertTrue(first.getConcept().getIri().matches("LPV_Brt_Crn_CDS_emr_dpr_01_Dsc_\\d+"), first.getConcept().getIri());
        assertEquals("CM_DiscoveryCode", first.getConcept().getScheme());

        MapResponse second = postMapping(req);
        assertFalse(second.getWasCreated());
        assertEquals(first.getConcept().getDbid(), second.getConcept().getDbid());
        assertEquals(first.getConcept().getIri(), second.getConcept().getIri());
    }

    @Test
    @Order(11)
    void mappingUnknownContextIsAnError() throws Exception {
        HttpResponse<String> r = send(request("/client/Mapping", "it-user", CLIENT)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(new MapRequest()
                        .setMapColumnValueRequest(new MapColumnValueRequest().setProvider("CM_Org_Barts")
                                .setColumn("nope").setValue(new MapValueRequest().setCode("x"))))))
                .build());
        assertEquals(500, r.statusCode());
        assertTrue(r.body().startsWith("{\"message\":\"Server error "), r.body());
    }

    // ===================== /api (Common + common/api endpoints) =====================

    @Test
    @Order(20)
    void codeSchemes() throws Exception {
        HttpResponse<String> r = get("/api/Common/CodeScheme", API);
        assertEquals(200, r.statusCode(), r.body());
        JsonNode list = JSON.readTree(r.body());
        assertEquals(3, list.size(), r.body());
        assertTrue(r.body().contains("\"value\":\"SNOMED CT\""), r.body());
    }

    @Test
    @Order(21)
    void searchCountsAllMatchesAndPages() throws Exception {
        // name LIKE 'Acute%': "Acute MI" (SNOMED) and "Acute myocardial infarction" (READ2), shortest name first
        JsonNode all = JSON.readTree(get("/api/Common/Concept/Search?term=Acute&pageSize=1", API).body());
        assertEquals(2, all.get("count").asInt(), all.toString());
        assertEquals(1, all.get("results").size());

        JsonNode page2 = JSON.readTree(get("/api/Common/Concept/Search?term=Acute&pageSize=1&page=2", API).body());
        assertEquals(2, page2.get("count").asInt());
        assertEquals(1, page2.get("results").size());
        assertNotEquals(all.get("results").get(0).get("id"), page2.get("results").get(0).get("id"));

        JsonNode snomedOnly = JSON.readTree(get("/api/Common/Concept/Search?term=Acute&scheme=3", API).body());
        assertEquals(1, snomedOnly.get("count").asInt());
        assertEquals("SN_57054005", snomedOnly.get("results").get(0).get("id").asText());
        assertEquals("SNOMED", snomedOnly.get("results").get(0).get("scheme").asText());

        JsonNode byCode = JSON.readTree(get("/api/Common/Concept/Search?term=2229", API).body());
        assertEquals(1, byCode.get("count").asInt());
    }

    @Test
    @Order(22)
    void relatedAndReverse() throws Exception {
        String rels = "?relationship=is_equivalent_to&relationship=is_subtype_of";
        JsonNode rel = JSON.readTree(get("/api/Common/Concept/" + q("R2_G30..") + "/Related" + rels, API).body());
        assertEquals("is_equivalent_to", rel.get(0).get("id").asText(), rel.toString());
        assertEquals("SN_22298006", rel.get(0).get("concepts").get(0).get("id").asText());

        JsonNode filtered = JSON.readTree(get("/api/Common/Concept/" + q("R2_G30..") + "/Related?relationship=is_subtype_of", API).body());
        assertEquals(0, filtered.size());

        JsonNode rev = JSON.readTree(get("/api/Common/Concept/SN_22298006/Related/Reverse" + rels, API).body());
        assertEquals(2, rev.size(), rev.toString());

        // Unchanged quirk of the original: JAX-RS injects an absent List @QueryParam as an EMPTY list (not null), so
        // the DAL's "relationships != null && !contains" filter drops everything unless ?relationship= is given.
        assertEquals("[]", get("/api/Common/Concept/" + q("R2_G30..") + "/Related", API).body());
    }

    @Test
    @Order(23)
    void rebuildTct() throws Exception {
        // unchanged quirk of the original: without ?force= the Boolean null is unboxed into rebuildTct(String, boolean)
        // and the endpoint fails with a NullPointerException (500)
        HttpResponse<String> noForce = send(request("/api/Common/RebuildTCT/is_subtype_of", "it-user", API)
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.noBody()).build());
        assertEquals(500, noForce.statusCode());

        HttpResponse<String> r = send(request("/api/Common/RebuildTCT/is_subtype_of?force=false", "it-user", API)
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.noBody()).build());
        // success leaves the status null: an empty 200
        assertNoValue(r);
        assertNotNull(row("SELECT level FROM concept_tct WHERE source = 14 AND property = 1 AND target = 6"));
        assertNotNull(row("SELECT level FROM concept_tct WHERE source = 3 AND property = 1 AND target = 2"));
    }

    @Test
    @Order(24)
    void cacheListShowsSchemeCodePrefixCache() throws Exception {
        HttpResponse<String> r = get("/api/cache/list", API);
        assertEquals(200, r.statusCode());
        assertTrue(r.body().contains("Scheme Code Prefix cache"), r.body());
    }

    // ===================== /management =====================

    @Test
    @Order(30)
    void documents() throws Exception {
        HttpResponse<String> r = get("/management/documents", MANAGEMENT);
        assertEquals(200, r.statusCode(), r.body());
        JsonNode doc = JSON.readTree(r.body()).get(0);
        assertEquals("InformationModel/dm/core", doc.get("path").asText());
        assertTrue(doc.get("drafts").asInt() >= 3, doc.toString());   // the concepts auto-created above
    }

    @Test
    @Order(31)
    void draftsAreDeflatedJson() throws Exception {
        HttpResponse<byte[]> r = sendForBytes(request("/management/documents/InformationModel/dm/core/drafts", "it-user", MANAGEMENT).GET().build());
        assertEquals(200, r.statusCode());
        JsonNode drafts = JSON.readTree(ManagementEndpoint.decompress(r.body()));
        assertEquals("InformationModel/dm/core", drafts.get("Document").asText());
        assertTrue(drafts.get("Concepts").toString().contains("\"id\":\"R2_XYZ12\""), drafts.toString());
    }

    @Test
    @Order(32)
    void importDocument() throws Exception {
        String document = """
                {
                  "document": "InformationModel/dm/test/1.0.3",
                  "Concepts": [
                    {"id": "TST", "name": "Test scheme", "is_subtype_of": {"id": "CodeScheme"}, "code_prefix": "TST_"},
                    {"id": "TST_1", "name": "Test one", "description": "First", "code": "1", "scheme": "TST",
                     "is_subtype_of": [{"id": "SN_22298006"}]}
                  ],
                  "TermMaps": [ {"term": "ticker trouble", "type": "CM_TermType1", "target": "TST_1"} ]
                }""";
        HttpResponse<String> r = send(request("/management/documents", "it-user", MANAGEMENT)
                .header("Content-Type", "application/octet-stream")
                .POST(HttpRequest.BodyPublishers.ofByteArray(ManagementEndpoint.compress(document.getBytes(StandardCharsets.UTF_8))))
                .build());
        assertEquals(200, r.statusCode(), r.body());
        assertEquals("Import complete", r.body());

        assertEquals("1.0.3", row("SELECT version FROM document WHERE path = 'InformationModel/dm/test'").get("version").asText());
        JsonNode c = row("SELECT c.code, s.id AS scheme FROM concept c JOIN concept s ON s.dbid = c.scheme WHERE c.id = 'TST_1'");
        assertEquals("1", c.get("code").asText());
        assertEquals("TST", c.get("scheme").asText());
        assertNotNull(row("SELECT 1 FROM concept_property_data d JOIN concept c ON c.dbid = d.dbid WHERE c.id = 'TST' AND d.value = 'TST_'"));
        assertEquals("TST_1", get("/client/Concept/Id?scheme=TST&code=1", CLIENT).body());
        // Term map stored the right way round (the original swapped type and target - fixed, see README "Term map import")
        assertNotNull(row("SELECT 1 FROM concept_term_map m JOIN concept typ ON typ.dbid = m.type JOIN concept tgt ON tgt.dbid = m.target"
                + " WHERE m.term = 'ticker trouble' AND typ.id = 'CM_TermType1' AND tgt.id = 'TST_1'"));
        assertNull(row("SELECT 1 FROM concept_term_map m JOIN concept typ ON typ.dbid = m.type"
                + " WHERE m.term = 'ticker trouble' AND typ.id = 'TST_1'"));
        // ...so IMClient's type/term lookup finds it (with the original it missed, and autoCreate made a duplicate)
        assertEquals(row("SELECT dbid FROM concept WHERE id = 'TST_1'").get("dbid").asText(),
                get("/client/Term?type=CM_TermType1&term=" + q("ticker trouble"), CLIENT).body());
        assertEquals("Running", get("/management/status", MANAGEMENT).body());
    }

    @Test
    @Order(33)
    void termMapExportImportRoundTripKeepsDirection() throws Exception {
        // term maps are exported as the drafts of document dbid 0 (IMManagementJDBCDAL.getDocumentDrafts)
        try (Connection c = db(); Statement s = c.createStatement()) {
            s.execute("SET SESSION sql_mode = CONCAT(@@sql_mode, ',NO_AUTO_VALUE_ON_ZERO')");
            s.execute("INSERT IGNORE INTO document (dbid, path, version) VALUES (0, 'InformationModel/termmaps', '1.0.0')");
        }
        HttpResponse<byte[]> export = sendForBytes(request("/management/documents/InformationModel/termmaps/drafts", "it-user", MANAGEMENT).GET().build());
        assertEquals(200, export.statusCode());
        JsonNode maps = JSON.readTree(ManagementEndpoint.decompress(export.body())).get("TermMaps");
        assertTrue(maps.toString().contains("{\"term\":\"ticker trouble\",\"type\":\"CM_TermType1\",\"target\":\"TST_1\"}"), maps.toString());

        // wipe the maps and import exactly what was exported
        try (Connection c = db(); Statement s = c.createStatement()) {
            s.execute("DELETE FROM concept_term_map WHERE draft = TRUE");
        }
        ObjectNode doc = JSON.createObjectNode().put("document", "InformationModel/termmaps/1.0.1");
        doc.set("TermMaps", maps);
        HttpResponse<String> r = send(request("/management/documents", "it-user", MANAGEMENT)
                .header("Content-Type", "application/octet-stream")
                .POST(HttpRequest.BodyPublishers.ofByteArray(ManagementEndpoint.compress(JSON.writeValueAsBytes(doc))))
                .build());
        assertEquals("Import complete", r.body());

        HttpResponse<byte[]> again = sendForBytes(request("/management/documents/InformationModel/termmaps/drafts", "it-user", MANAGEMENT).GET().build());
        assertEquals(maps.size(), JSON.readTree(ManagementEndpoint.decompress(again.body())).get("TermMaps").size());
        assertTrue(JSON.readTree(ManagementEndpoint.decompress(again.body())).get("TermMaps").toString()
                .contains("{\"term\":\"ticker trouble\",\"type\":\"CM_TermType1\",\"target\":\"TST_1\"}"));
    }

    // ===================== /public =====================

    @Test
    @Order(40)
    void dbidMapStreamsTsvWithoutAuth() throws Exception {
        HttpResponse<String> drafts = send(request("/public/DbidMap?start=0", null, null).GET().build());
        assertEquals(200, drafts.statusCode());
        String[] lines = drafts.body().split("\n");
        assertEquals("dbid\tscheme\tcode", lines[0]);
        assertTrue(drafts.body().contains("\tREAD2\tXYZ12\n"), drafts.body());     // draft only (default)
        assertFalse(drafts.body().contains("\tSNOMED\t22298006\n"), drafts.body());

        HttpResponse<String> all = send(request("/public/DbidMap?start=6&end=8&draftOnly=false", null, null).GET().build());
        assertEquals("dbid\tscheme\tcode\n6\tSNOMED\t22298006\n8\tREAD2\tG30..\n", all.body());
    }
}
