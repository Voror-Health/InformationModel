package org.endeavourhealth.im;

import org.junit.AfterClass;
import org.junit.Assume;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;

import static org.junit.Assert.assertEquals;

/**
 * Opt-in: runs each exporter's SQL (row count + streamed export, setFetchSize(Integer.MIN_VALUE)) against a real
 * MySQL 8.4. Runs only with -Dim.test.mysql.url=jdbc:mysql://host:port/?params (server URL, no database). Creates
 * and drops its own two databases. The reference/IM tables are test-only: just the columns the exporters select
 * (the live DDL is not in any source).
 *
 * The connections are opened here, not through ConfigHelper (which reads CONFIG_JDBC_* from the environment, set to
 * an unreachable DB in surefire); ConfigHelper is covered by running the jar (see README).
 */
public class ExportersMySqlTest {
    private static final String IM = "vhp_im_tools_it_ce_im";
    private static final String REF = "vhp_im_tools_it_ce_ref";
    private static String serverUrl;
    private static String user;
    private static String password;

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @BeforeClass
    public static void createDatabases() throws Exception {
        serverUrl = System.getProperty("im.test.mysql.url", "");
        Assume.assumeTrue("set -Dim.test.mysql.url to run", !serverUrl.isEmpty());
        user = System.getProperty("im.test.mysql.username", "root");
        password = System.getProperty("im.test.mysql.password", "");

        try (Connection conn = DriverManager.getConnection(serverUrl, user, password);
             Statement stmt = conn.createStatement()) {
            for (String db : new String[]{IM, REF}) {
                stmt.executeUpdate("DROP DATABASE IF EXISTS " + db);
                stmt.executeUpdate("CREATE DATABASE " + db);
            }
            stmt.executeUpdate("CREATE TABLE " + IM + ".concept (dbid INT AUTO_INCREMENT PRIMARY KEY, document INT NOT NULL, "
                + "id VARCHAR(140) NOT NULL, draft BOOLEAN NOT NULL DEFAULT FALSE, name VARCHAR(255), description TEXT, "
                + "scheme INT, code VARCHAR(50), use_count INT NOT NULL DEFAULT 0)");
            stmt.executeUpdate("INSERT INTO " + IM + ".concept (dbid, document, id, name, description, scheme, code) VALUES "
                + "(1, 1, 'SNOMED', 'Snomed', NULL, NULL, NULL), "
                + "(2, 1, 'SN_100', 'Tab\there', 'Line\nbreak', 1, '100')");

            stmt.executeUpdate("CREATE TABLE " + REF + ".emis_clinical_code (code_id BIGINT PRIMARY KEY, code_type VARCHAR(50), "
                + "read_term VARCHAR(255), read_code VARCHAR(50), snomed_concept_id BIGINT, snomed_description_id BIGINT, "
                + "snomed_term VARCHAR(255), national_code VARCHAR(50), national_code_category VARCHAR(100), "
                + "national_code_description VARCHAR(255), adjusted_code VARCHAR(50), is_emis_code BOOLEAN, dt_last_updated DATETIME)");
            stmt.executeUpdate("CREATE TABLE " + REF + ".emis_clinical_code_hiearchy (code_id BIGINT, parent_code_id BIGINT)");
            stmt.executeUpdate("INSERT INTO " + REF + ".emis_clinical_code VALUES "
                + "(1, 'Obs', 'Read term', 'R1', 100, 1001, 'Snomed term', NULL, NULL, NULL, 'R1', 1, '2022-01-01 10:00:00'), "
                + "(2, 'Obs', 'Read term 2', 'R2', 200, 2001, 'Snomed term 2', NULL, NULL, NULL, 'R2', 0, '2022-01-01 10:00:00')");
            stmt.executeUpdate("INSERT INTO " + REF + ".emis_clinical_code_hiearchy VALUES (2, 1)");

            stmt.executeUpdate("CREATE TABLE " + REF + ".emis_drug_code (code_id BIGINT PRIMARY KEY, dmd_concept_id BIGINT, "
                + "dmd_term VARCHAR(255), dt_last_updated DATETIME)");
            stmt.executeUpdate("INSERT INTO " + REF + ".emis_drug_code VALUES (10, 3000, 'Paracetamol', '2022-01-01 10:00:00')");

            stmt.executeUpdate("CREATE TABLE " + REF + ".tpp_ctv3_lookup_2 (ctv3_code VARCHAR(5) PRIMARY KEY, ctv3_term VARCHAR(255))");
            stmt.executeUpdate("INSERT INTO " + REF + ".tpp_ctv3_lookup_2 VALUES ('Y0001', 'Local'), ('Y0002', 'Local 2')");
            stmt.executeUpdate("CREATE TABLE " + REF + ".tpp_ctv3_to_snomed (ctv3_code VARCHAR(5), snomed_concept_id BIGINT)");
            stmt.executeUpdate("INSERT INTO " + REF + ".tpp_ctv3_to_snomed VALUES ('Y0001', 100)");
        }
    }

    @AfterClass
    public static void dropDatabases() throws Exception {
        if (serverUrl == null || serverUrl.isEmpty())
            return;
        try (Connection conn = DriverManager.getConnection(serverUrl, user, password);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("DROP DATABASE IF EXISTS " + IM);
            stmt.executeUpdate("DROP DATABASE IF EXISTS " + REF);
        }
    }

    @Test
    public void newConcepts() throws Exception {
        List<String> rows = export(new NewConceptExporter(), IM, 2);
        assertEquals("1\tSNOMED\tSnomed\tNULL\tNULL\tNULL\t0\t0", rows.get(0));
        assertEquals("2\tSN_100\tTab\\there\tLine\\nbreak\tSNOMED\t100\t0\t0", rows.get(1));
    }

    @Test
    public void emisMap() throws Exception {
        List<String> rows = export(new EmisMapExporter(), REF, 2);
        assertEquals("2\tObs\tRead term 2\tR2\t200\t2001\tSnomed term 2\tNULL\tNULL\tNULL\tR2\t0\t2022-01-01 10:00:00\t1", rows.get(1));
    }

    @Test
    public void emisDrugs() throws Exception {
        assertEquals("10\t3000\tParacetamol\t2022-01-01 10:00:00", export(new EmisDrugExporter(), REF, 1).get(0));
    }

    @Test
    public void tppConcepts() throws Exception {
        assertEquals("Y0001\tLocal", export(new TPPConceptExporter(), REF, 2).get(0));
    }

    @Test
    public void tppMap() throws Exception {
        assertEquals("Y0001\t100", export(new TPPMapExporter(), REF, 1).get(0));
    }

    private List<String> export(BaseExporter exporter, String db, int expectedRows) throws Exception {
        File out = tmp.newFile();
        try (Connection conn = DriverManager.getConnection(withDatabase(serverUrl, db), user, password)) {
            assertEquals(expectedRows, exporter.getRowCountFromDatabase(conn));
            exporter.exportNewRows(conn, out.getPath());
        }
        List<String> rows = Files.readAllLines(out.toPath(), StandardCharsets.UTF_8);
        assertEquals(expectedRows, rows.size());
        return rows;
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
