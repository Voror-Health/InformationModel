package org.endeavourhealth.informationmodel;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Opt-in end-to-end run of the TRUD import against a real MySQL 8.4, on a tiny RF2 release (three concepts plus
 * the "is a" attribute) built in a temp folder, followed by the patch_live.sql script.
 *
 * Runs only with -Dim.test.mysql.url=jdbc:mysql://host:port/?params (server URL, no database) and only on Windows:
 * the importer's RF2 file patterns use '\' as the path separator (unchanged from the original). It creates and drops
 * its own database and the fixed-name {@code im_patch} schema the tool writes to, so use a throwaway server. The
 * account needs CREATE/DROP and SYSTEM_VARIABLES_ADMIN (the "secure" mode runs SET GLOBAL local_infile=1).
 *
 * The IM schema here is test-only: concept / concept_property_object as in vhp-information-model's reconstructed
 * schema plus the {@code updated} columns this tool selects on (DATETIME(3), so rows written in the same second as
 * the run's start are not missed - the live column type is unknown).
 */
public class ImporterMySqlTest {
    private static final String DB = "vhp_im_tools_it_trud";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private String serverUrl;
    private String user;
    private String password;

    @Before
    public void setUp() throws Exception {
        serverUrl = System.getProperty("im.test.mysql.url", "");
        Assume.assumeTrue("set -Dim.test.mysql.url to run", !serverUrl.isEmpty());
        Assume.assumeTrue("RF2 file patterns are Windows paths", File.separatorChar == '\\');
        user = System.getProperty("im.test.mysql.username", "root");
        password = System.getProperty("im.test.mysql.password", "");

        try (Connection conn = DriverManager.getConnection(serverUrl, user, password);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("DROP DATABASE IF EXISTS im_patch");
            stmt.executeUpdate("DROP DATABASE IF EXISTS " + DB);
            stmt.executeUpdate("CREATE DATABASE " + DB);
            stmt.executeUpdate("USE " + DB);
            stmt.executeUpdate("CREATE TABLE concept (dbid INT AUTO_INCREMENT, document INT NOT NULL, "
                + "id VARCHAR(140) COLLATE utf8mb4_bin NOT NULL, draft BOOLEAN NOT NULL DEFAULT FALSE, name VARCHAR(255), "
                + "description TEXT, scheme INT, code VARCHAR(50) COLLATE utf8mb4_bin, use_count INT NOT NULL DEFAULT 0, "
                + "updated DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3), "
                + "PRIMARY KEY (dbid), UNIQUE INDEX concept_id_uq (id), UNIQUE INDEX concept_scheme_code_uq (scheme, code)"
                + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
            stmt.executeUpdate("CREATE TABLE concept_property_object (dbid INT NOT NULL, `group` INT NOT NULL DEFAULT 0, "
                + "property INT NOT NULL, value INT NOT NULL, "
                + "updated DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3), "
                + "INDEX cpo_dbid_property_idx (dbid, property), INDEX cpo_value_property_idx (value, property)"
                + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
            stmt.executeUpdate("CREATE TABLE concept_tct (source INT NOT NULL, property INT NOT NULL, target INT NOT NULL, "
                + "level INT NOT NULL, PRIMARY KEY (source, property, target)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");

            // dbid 1: the SNOMED scheme; 2: "is a"; 3..5: existing SNOMED concepts; 6: some other property
            stmt.executeUpdate("INSERT INTO concept (dbid, document, id, name, scheme, code) VALUES "
                + "(1, 1, 'SNOMED', 'Snomed-CT', NULL, NULL), "
                + "(2, 1, 'SN_116680003', 'Is a', 1, '116680003'), "
                + "(3, 1, 'SN_100', 'Root', 1, '100'), "
                + "(4, 1, 'SN_200', 'Child', 1, '200'), "
                + "(5, 1, 'SN_300', 'Moved', 1, '300'), "
                + "(6, 1, 'OTHER_PROP', 'Other', NULL, NULL)");
            // existing hierarchy: 200 -> 100, 300 -> 200 (RF2 below moves 300 under 100)
            stmt.executeUpdate("INSERT INTO concept_property_object (dbid, `group`, property, value, updated) VALUES "
                + "(4, 0, 2, 3, '2020-01-01'), (5, 0, 2, 4, '2020-01-01')");
            // a non "is a" TCT row, kept by patch_live.sql
            stmt.executeUpdate("INSERT INTO concept_tct (source, property, target, level) VALUES (5, 6, 3, 0), (5, 2, 4, 0)");
        }
    }

    @After
    public void tearDown() throws Exception {
        if (serverUrl == null || serverUrl.isEmpty())
            return;
        try (Connection conn = DriverManager.getConnection(serverUrl, user, password);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("DROP DATABASE IF EXISTS im_patch");
            stmt.executeUpdate("DROP DATABASE IF EXISTS " + DB);
        }
    }

    @Test
    public void importsReleaseAndPatchesLive() throws Exception {
        File folder = writeRf2Release(tmp.getRoot().toPath());

        String url = withDatabase(serverUrl, DB) + (serverUrl.contains("?") ? "&" : "?")
            + "user=" + user + "&password=" + password + "&allowLoadLocalInfile=true";
        new Importer(url).execute(folder.getPath(), true);

        try (Connection conn = DriverManager.getConnection(withDatabase(serverUrl, DB), user, password);
             Statement stmt = conn.createStatement()) {
            // new concept 400 added to the IM and to the patch
            assertEquals("SN_400", one(stmt, "SELECT GROUP_CONCAT(id) FROM im_patch.concept_new"));
            assertEquals("Newbie (disorder)", one(stmt, "SELECT name FROM concept WHERE id = 'SN_400'"));
            // 300 -> 200 deprecated, 300 -> 100 added
            assertEquals("5,2,4,0", one(stmt, "SELECT CONCAT_WS(',', dbid, property, value, `group`) FROM im_patch.cpo_delete"));
            assertEquals("SN_300,SN_116680003,SN_100,0", one(stmt, "SELECT CONCAT_WS(',', concept, property, value, `group`) FROM im_patch.cpo_new"));
            // Behaviour of the original kept as is: relationships are saved before new concepts, so the new
            // concept's own "is a" (400 -> 100) is not written.
            assertEquals("0", one(stmt, "SELECT COUNT(*) FROM concept_property_object cpo JOIN concept c ON c.dbid = cpo.dbid WHERE c.id = 'SN_400'"));

            // closure loaded with LOAD DATA LOCAL INFILE (secure mode)
            List<String> tct = all(stmt, "SELECT CONCAT(source, '>', target, ':', level) FROM im_patch.concept_tct_meta ORDER BY 1");
            // (level of 300 > 100 is 0 or 1 depending on which parent the closure walks first - HashMap order)
            assertTrue(tct.toString(), tct.stream().anyMatch(r -> r.startsWith("SN_300>SN_100:")));
            assertTrue(tct.toString(), tct.contains("SN_200>SN_100:0"));
            assertTrue(tct.toString(), tct.contains("SN_300>SN_300:-1"));
            // Behaviour of the original kept as is: loadCPOData LEFT JOINs cpo_delete without filtering on it, so
            // the deprecated 300 -> 200 is still in the closure.
            assertTrue(tct.toString(), tct.contains("SN_300>SN_200:0"));

            // then the documented live patch (patch_live.sql), run in the IM database
            for (String sql : statements(Path.of("src/main/database/patch_live.sql")))
                stmt.execute(sql);

            assertEquals("2", one(stmt, "SELECT @isa"));
            List<String> live = all(stmt, "SELECT CONCAT(s.id, '>', t.id, ':', tct.property, ':', tct.level) FROM concept_tct tct "
                + "JOIN concept s ON s.dbid = tct.source JOIN concept t ON t.dbid = tct.target ORDER BY 1");
            assertTrue(live.toString(), live.stream().anyMatch(r -> r.startsWith("SN_300>SN_100:2:")));
            assertTrue(live.toString(), live.stream().noneMatch(r -> r.startsWith("SN_400>")));   // 400 has no "is a" rows (see above)
            assertTrue(live.toString(), live.contains("SN_300>SN_100:6:0"));        // non "is a" row kept
            assertTrue("old TCT kept as concept_tct_old", one(stmt, "SELECT COUNT(*) FROM concept_tct_old").equals("2"));
        }
    }

    // ------------------------------------------------------------------------------------------------------------

    /** A minimal International + UK Clinical + UK Drug RF2 snapshot; only the International part has rows. */
    private static File writeRf2Release(Path root) throws Exception {
        String clinical = "999001261000000100";
        String gbEnglish = "900000000000508004";
        String fsn = "900000000000003001";

        Path intl = root.resolve("SnomedCT_InternationalRF2_PRODUCTION_20220131T120000Z").resolve("Snapshot");
        write(intl.resolve("Terminology/sct2_Concept_Snapshot_INT_20220131.txt"),
            "id\teffectiveTime\tactive\tmoduleId\tdefinitionStatusId",
            "116680003\t20020131\t1\t900000000000207008\t900000000000074008",
            "100\t20020131\t1\t900000000000207008\t900000000000074008",
            "200\t20020131\t1\t900000000000207008\t900000000000074008",
            "300\t20020131\t1\t900000000000207008\t900000000000074008",
            "400\t20220131\t1\t900000000000207008\t900000000000074008");
        write(intl.resolve("Terminology/sct2_Description_Snapshot-en_INT_20220131.txt"),
            "id\teffectiveTime\tactive\tmoduleId\tconceptId\tlanguageCode\ttypeId\tterm\tcaseSignificanceId",
            "1001\t20020131\t1\t900000000000207008\t116680003\ten\t" + fsn + "\tIs a (attribute)\t900000000000448009",
            "1002\t20020131\t1\t900000000000207008\t100\ten\t" + fsn + "\tRoot (disorder)\t900000000000448009",
            "1003\t20020131\t1\t900000000000207008\t200\ten\t" + fsn + "\tChild (disorder)\t900000000000448009",
            "1004\t20020131\t1\t900000000000207008\t300\ten\t" + fsn + "\tMoved (disorder)\t900000000000448009",
            "1005\t20220131\t1\t900000000000207008\t400\ten\t" + fsn + "\tNewbie (disorder)\t900000000000448009");
        write(intl.resolve("Refset/Language/der2_cRefset_LanguageSnapshot-en_INT_20220131.txt"),
            "id\teffectiveTime\tactive\tmoduleId\trefsetId\treferencedComponentId\tacceptabilityId",
            "a1\t20020131\t1\t900000000000207008\t" + gbEnglish + "\t1001\t900000000000548007",
            "a2\t20020131\t1\t900000000000207008\t" + gbEnglish + "\t1002\t900000000000548007",
            "a3\t20020131\t1\t900000000000207008\t" + gbEnglish + "\t1003\t900000000000548007",
            "a4\t20020131\t1\t900000000000207008\t" + clinical + "\t1004\t900000000000548007",
            "a5\t20220131\t1\t900000000000207008\t" + gbEnglish + "\t1005\t900000000000548007");
        write(intl.resolve("Terminology/sct2_Relationship_Snapshot_INT_20220131.txt"),
            "id\teffectiveTime\tactive\tmoduleId\tsourceId\tdestinationId\trelationshipGroup\ttypeId\tcharacteristicTypeId\tmodifierId",
            "r1\t20020131\t1\t900000000000207008\t200\t100\t0\t116680003\t900000000000011006\t900000000000451002",
            "r2\t20220131\t1\t900000000000207008\t300\t100\t0\t116680003\t900000000000011006\t900000000000451002",
            "r3\t20020131\t0\t900000000000207008\t300\t200\t0\t116680003\t900000000000011006\t900000000000451002",
            "r4\t20220131\t1\t900000000000207008\t400\t100\t0\t116680003\t900000000000011006\t900000000000451002");

        String[][] uk = {
            {"SnomedCT_UKClinicalRF2_PRODUCTION_20220202T000001Z", "UKCL", "GB1000000"},
            {"SnomedCT_UKDrugRF2_PRODUCTION_20220202T000001Z", "UKDG", "GB1000001"},
        };
        for (String[] r : uk) {
            Path p = root.resolve(r[0]).resolve("Snapshot");
            write(p.resolve("Terminology/sct2_Concept_" + r[1] + "Snapshot_" + r[2] + "_20220202.txt"), "id\teffectiveTime\tactive\tmoduleId\tdefinitionStatusId");
            write(p.resolve("Terminology/sct2_Description_" + r[1] + "Snapshot-en_" + r[2] + "_20220202.txt"), "id\teffectiveTime\tactive\tmoduleId\tconceptId\tlanguageCode\ttypeId\tterm\tcaseSignificanceId");
            write(p.resolve("Refset/Language/der2_cRefset_Language" + r[1] + "Snapshot-en_" + r[2] + "_20220202.txt"), "id\teffectiveTime\tactive\tmoduleId\trefsetId\treferencedComponentId\tacceptabilityId");
            write(p.resolve("Terminology/sct2_Relationship_" + r[1] + "Snapshot_" + r[2] + "_20220202.txt"), "id\teffectiveTime\tactive\tmoduleId\tsourceId\tdestinationId\trelationshipGroup\ttypeId\tcharacteristicTypeId\tmodifierId");
        }
        return root.toFile();
    }

    private static void write(Path file, String... lines) throws Exception {
        Files.createDirectories(file.getParent());
        Files.write(file, (String.join("\r\n", lines) + "\r\n").getBytes(StandardCharsets.UTF_8));
    }

    /** The script's statements (split on ';' at end of line; it has no ';' inside statements). */
    private static List<String> statements(Path script) throws Exception {
        List<String> out = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        for (String line : Files.readAllLines(script, StandardCharsets.UTF_8)) {
            if (line.trim().startsWith("--"))
                continue;
            sb.append(line).append('\n');
            if (line.trim().endsWith(";")) {
                out.add(sb.toString().trim().replaceAll(";$", ""));
                sb.setLength(0);
            }
        }
        return out;
    }

    private static String one(Statement stmt, String sql) throws Exception {
        try (ResultSet rs = stmt.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }

    private static List<String> all(Statement stmt, String sql) throws Exception {
        List<String> out = new ArrayList<>();
        try (ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next())
                out.add(rs.getString(1));
        }
        return out;
    }

    /** jdbc:mysql://h:p/?x=y -> jdbc:mysql://h:p/db?x=y */
    static String withDatabase(String url, String db) {
        int q = url.indexOf('?');
        String base = q < 0 ? url : url.substring(0, q);
        String params = q < 0 ? "" : url.substring(q);
        int hostStart = base.indexOf("//") + 2;
        int slash = base.indexOf('/', hostStart);
        base = slash < 0 ? base + "/" : base.substring(0, slash + 1);
        return base + db + params;
    }
}
