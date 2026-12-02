package org.endeavourhealth.im.imv2receiver;

import com.amazonaws.services.s3.AmazonS3;
import org.endeavourhealth.common.config.TestConfigManager;
import org.junit.AfterClass;
import org.junit.Assume;
import org.junit.BeforeClass;
import org.junit.Test;

import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Opt-in: runs SetImporter's import (download from S3, value_set / value_set_member SQL, delete from S3) against a
 * real MySQL 8.4 and the {@link S3Stub}. Runs only with -Dim.test.mysql.url=jdbc:mysql://host:port/?params (server
 * URL, no database; e.g. allowPublicKeyRetrieval=true for caching_sha2_password without TLS). It creates and drops
 * its own database.
 *
 * The connection pool is built from the {@code database} config row, as in production, through ConfigManager
 * (pointed at an in-memory row set by TestConfigManager). getSetFromIM2() itself is not called because the S3
 * client it builds always talks to real AWS (only bucket/region/keys are configurable), so the test calls the
 * private importFiles(s3, filenames) it hands over to.
 */
public class SetImporterMySqlTest {
    private static final String DB = "vhp_im_tools_it_imv2";
    private static String serverUrl;
    private static String user;
    private static String password;

    @BeforeClass
    public static void createDatabase() throws Exception {
        serverUrl = System.getProperty("im.test.mysql.url", "");
        Assume.assumeTrue("set -Dim.test.mysql.url to run", !serverUrl.isEmpty());
        user = System.getProperty("im.test.mysql.username", "root");
        password = System.getProperty("im.test.mysql.password", "");

        try (Connection conn = DriverManager.getConnection(serverUrl, user, password);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("DROP DATABASE IF EXISTS " + DB);
            stmt.executeUpdate("CREATE DATABASE " + DB);
            stmt.executeUpdate("USE " + DB);
            // as in vhp-information-model's reconstructed IM schema (cut down to what SetImporter touches)
            stmt.executeUpdate("CREATE TABLE concept (dbid INT AUTO_INCREMENT PRIMARY KEY, document INT NOT NULL DEFAULT 1, "
                + "id VARCHAR(140) COLLATE utf8mb4_bin NOT NULL, name VARCHAR(255), UNIQUE INDEX concept_id_uq (id)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
            stmt.executeUpdate("CREATE TABLE value_set (dbid INT AUTO_INCREMENT PRIMARY KEY, id VARCHAR(50) NOT NULL, "
                + "name VARCHAR(150) NOT NULL, UNIQUE INDEX value_set_id_uq (id)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
            stmt.executeUpdate("CREATE TABLE value_set_member (dbid INT AUTO_INCREMENT PRIMARY KEY, value_set INT NOT NULL, "
                + "concept INT NOT NULL, UNIQUE INDEX value_set_member_value_set_uq (value_set, concept)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
            stmt.executeUpdate("INSERT INTO concept (id, name) VALUES ('SN_12573', 'a'), ('SN_76895', 'b'), ('SN_11111', 'c'), ('SN_22222', 'd')");
            // existing set whose members get replaced
            stmt.executeUpdate("INSERT INTO value_set (id, name) VALUES ('VSET_OLD', 'Old set')");
            stmt.executeUpdate("INSERT INTO value_set_member (value_set, concept) SELECT v.dbid, c.dbid FROM value_set v, concept c WHERE v.id = 'VSET_OLD' AND c.id = 'SN_22222'");
        }

        Map<String, String> rows = new HashMap<>();
        rows.put("database", "{\"url\": \"" + withDatabase(serverUrl, DB) + "\", \"username\": \"" + user
            + "\", \"password\": \"" + password + "\", \"class\": \"com.mysql.cj.jdbc.Driver\", \"min\": 1, \"max\": 2}");
        TestConfigManager.use(rows);
    }

    @AfterClass
    public static void dropDatabase() throws Exception {
        if (serverUrl == null || serverUrl.isEmpty())
            return;
        try (Connection conn = DriverManager.getConnection(serverUrl, user, password);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("DROP DATABASE IF EXISTS " + DB);
        }
    }

    @Test
    public void importsSetsInTimestampOrderAndDeletesTheFiles() throws Exception {
        try (S3Stub api = new S3Stub()) {
            AmazonS3 s3 = api.client();
            String header = "set\tname\tmember\n";
            // later file: replaces VSET_A's members
            api.put("im-inbound-dev", "2022.02.25.12:00:00_valueset.tsv", header
                + "VSET_A\tSet A\tSN_76895\n");
            api.put("im-inbound-dev", "2022.02.25.11:45:00_valueset.tsv", header
                + "VSET_A\tSet A\tSN_12573\n"
                + "VSET_A\tSet A\tSN_76895\n"
                + "VSET_OLD\tOld set\tSN_11111\n");

            SetImporter importer = new SetImporter();
            List<String> filenames = new ArrayList<>(Arrays.asList("2022.02.25.12:00:00_valueset.tsv", "2022.02.25.11:45:00_valueset.tsv"));
            importer.sortFileNames(filenames);

            Method importFiles = SetImporter.class.getDeclaredMethod("importFiles", AmazonS3.class, List.class);
            importFiles.setAccessible(true);
            importFiles.invoke(importer, s3, filenames);

            assertTrue("files deleted from the bucket", api.buckets.get("im-inbound-dev").isEmpty());
            s3.shutdown();
        }

        try (Connection conn = DriverManager.getConnection(withDatabase(serverUrl, DB), user, password);
             Statement stmt = conn.createStatement()) {
            assertEquals("SN_76895", members(stmt, "VSET_A"));
            assertEquals("SN_11111", members(stmt, "VSET_OLD"));
            try (ResultSet rs = stmt.executeQuery("SELECT name FROM value_set WHERE id = 'VSET_A'")) {
                rs.next();
                assertEquals("Set A", rs.getString(1));
            }
        }
    }

    private static String members(Statement stmt, String setId) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (ResultSet rs = stmt.executeQuery("SELECT c.id FROM value_set v JOIN value_set_member m ON m.value_set = v.dbid "
            + "JOIN concept c ON c.dbid = m.concept WHERE v.id = '" + setId + "' ORDER BY c.id")) {
            while (rs.next())
                sb.append(sb.length() == 0 ? "" : ",").append(rs.getString(1));
        }
        return sb.toString();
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
