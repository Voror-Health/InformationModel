package org.endeavourhealth.im.dal;

import org.endeavourhealth.im.models.*;

import java.io.IOException;
import java.io.Writer;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;

public class CommonJDBCDAL {
    private static String tctRebuildStatus;

    public List<KVP> getCodeSchemes() throws SQLException {
        List<KVP> result = new ArrayList<>();

        String sql = "SELECT c.dbid, c.name\n" +
            "FROM concept c\n" +
            "JOIN concept st ON st.id = 'is_subtype_of'\n" +
            "JOIN concept cs ON cs.id = 'CodeScheme'\n" +
            "JOIN concept_property_object o ON c.dbid = o.dbid  AND o.property = st.dbid AND o.value = cs.dbid\n";

        try (        Connection conn = ConnectionPool.getInstance().pop();
                     PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                result.add(new KVP()
                    .setKey(rs.getInt("dbid"))
                    .setValue(rs.getString("name"))
                );
            }
        }

        return result;
    }

    public SearchResult search(String term, List<Integer> schemes, Integer page, Integer pageSize) throws SQLException {
        SearchResult result = new SearchResult();

        if (page == null) page = 1;
        if (pageSize == null) pageSize = 15;
        int offset = (page - 1) * pageSize;

        // VHP port: the original used SELECT SQL_CALC_FOUND_ROWS ... then SELECT FOUND_ROWS() on a *second* pooled
        // connection. FOUND_ROWS() is per session, so the count could come from another request's query, and both
        // are deprecated in MySQL 8.0.17+. The total is now a COUNT(*) with the same FROM/WHERE, on the same
        // connection - the same number SQL_CALC_FOUND_ROWS gave (the LIMIT is ignored by both).
        String from = "FROM concept c\n" +
            "JOIN concept s ON s.dbid = c.scheme\n" +
            "WHERE (c.name LIKE ? OR c.code LIKE ?)\n";

        if (schemes != null && schemes.size() > 0)
            from += "AND c.scheme IN (" + DALHelper.inListParams(schemes.size()) + ")";

        String sql = "SELECT c.id, c.name, s.id as scheme, c.code\n" +
            from +
            "ORDER BY LENGTH(c.name)\n" +
            "LIMIT ?,?";

        String countSql = "SELECT COUNT(*)\n" + from;

        try (Connection conn = ConnectionPool.getInstance().pop()) {
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                int i = setSearchParams(stmt, term, schemes);
                stmt.setInt(i++, offset);
                stmt.setInt(i++, pageSize);

                try (ResultSet rs = stmt.executeQuery()) {
                    while (rs.next()) {
                        CodeableConcept concept = new CodeableConcept();
                        concept
                            .setScheme(rs.getString("scheme"))
                            .setCode(rs.getString("code"))
                            .setId(rs.getString("id"))
                            .setName(rs.getString("name"));
                        result.getResults().add(concept);
                    }
                }
            }

            try (PreparedStatement statement = conn.prepareStatement(countSql)) {
                setSearchParams(statement, term, schemes);
                try (ResultSet rs = statement.executeQuery()) {
                    rs.next();
                    result.setCount(rs.getInt(1));
                }
            }
        }

        return result;
    }

    private static int setSearchParams(PreparedStatement stmt, String term, List<Integer> schemes) throws SQLException {
        int i = 1;
        stmt.setString(i++, term + '%');
        stmt.setString(i++, term + '%');

        if (schemes != null) {
            for (int s : schemes)
                stmt.setInt(i++, s);
        }
        return i;
    }

    public List<Related> getRelated(String id, List<String> relationships) throws SQLException {
        List<Related> result = new ArrayList<>();

        String sql = "SELECT op.id AS rel_id, op.name AS rel_name, ov.id, ov.name, s.id as scheme, ov.code\n" +
            "FROM concept c\n" +
            "JOIN concept_property_object o ON o.dbid = c.dbid\n" +
            "JOIN concept op ON op.dbid = o.property\n" +
            "JOIN concept ov ON ov.dbid = o.value\n" +
            "JOIN concept s ON s.dbid = ov.scheme\n" +
            "WHERE c.id = ?";

        String lastRelId = "";
        Related rel = null;


        try (Connection conn = ConnectionPool.getInstance().pop();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, id);

            try (ResultSet rs = stmt.executeQuery()) {

                while (rs.next()) {
                    String relId = rs.getString("rel_id");

                    if (relationships != null && !relationships.contains(relId))
                        continue;

                    if (!relId.equals(lastRelId)) {
                        lastRelId = relId;

                        result.add(
                            rel = new Related()
                                .setId(relId)
                                .setName(rs.getString("rel_name"))
                        );
                    }

                    CodeableConcept cc = new CodeableConcept();
                    cc.setScheme(rs.getString("scheme"))
                        .setCode(rs.getString("code"))
                        .setId(rs.getString("id"))
                        .setName(rs.getString("name"));

                    rel.getConcepts().add(cc);
                }
            }
        }

        return result;
    }

    public List<Related> getReverseRelated(String id, List<String> relationships) throws SQLException {
        List<Related> result = new ArrayList<>();

        String sql = "SELECT op.id AS rel_id, op.name AS rel_name, c.id, c.name, s.id as scheme, c.code\n" +
            "FROM concept c\n" +
            "JOIN concept_property_object o ON o.dbid = c.dbid\n" +
            "JOIN concept op ON op.dbid = o.property\n" +
            "JOIN concept ov ON ov.dbid = o.value\n" +
            "JOIN concept s ON s.dbid = c.scheme\n" +
            "WHERE ov.id = ?";

        String lastRelId = "";
        Related rel = null;

        try (Connection conn = ConnectionPool.getInstance().pop();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, id);

            try (ResultSet rs = stmt.executeQuery()) {

                while (rs.next()) {
                    String relId = rs.getString("rel_id");

                    if (relationships != null && !relationships.contains(relId))
                        continue;

                    if (!relId.equals(lastRelId)) {
                        lastRelId = relId;

                        result.add(
                            rel = new Related()
                                .setId(relId)
                                .setName(rs.getString("rel_name"))
                        );
                    }

                    CodeableConcept cc = new CodeableConcept();
                    cc.setScheme(rs.getString("scheme"))
                        .setCode(rs.getString("code"))
                        .setId(rs.getString("id"))
                        .setName(rs.getString("name"));

                    rel.getConcepts().add(cc);
                }
            }
        }

        return result;
    }

    public String getTctRebuildStatus() {
        return tctRebuildStatus;
    }

    public String rebuildTct(String relationship, boolean force) throws SQLException {
        if (tctRebuildStatus != null && !force)
            return tctRebuildStatus;

        String status = "TCT: '" + relationship + "' " + (force ? "(Force) : " : ": ");


        int rows = 0;
        tctRebuildStatus = status + "Intializing...";

        try (Connection conn = ConnectionPool.getInstance().pop()) {
            tctRebuildStatus = status + "Clearing...";
            String sql = "DELETE t\n" +
                "FROM concept_tct t\n" +
                "JOIN concept c ON c.dbid = t.property\n" +
                "WHERE c.id = ?";
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, relationship);
                rows = stmt.executeUpdate();
            }

            sql = "INSERT INTO concept_tct\n" +
                "(source, property, level, target)\n" +
                "SELECT o.dbid, o.property, 1, o.value\n" +
                "FROM concept_property_object o\n" +
                "JOIN concept p ON p.dbid = o.property\n" +
                "WHERE p.id = ?";
            tctRebuildStatus = status + "Cleared " + rows + ", Seeding...";
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, relationship);
                rows = stmt.executeUpdate();
            }

            int level = 1;
            sql = "REPLACE INTO concept_tct\n" +
                "(source, property, level, target)\n" +
                "SELECT t.source, o.property, t.level + 1, o.value\n" +
                "FROM concept p\n" +
                "JOIN concept_tct t ON t.property = p.dbid AND t.level = ?\n" +
                "JOIN concept_property_object o ON o.dbid = t.target AND o.property = p.dbid\n" +
                "WHERE p.id = ?";

            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(2, relationship);
                while (rows > 0) {
                    tctRebuildStatus = status + "level " + level + " parents of " + rows + " concept(s)...";
                    stmt.setInt(1, level);
                    rows = stmt.executeUpdate();
                    level++;
                }
            }

            tctRebuildStatus = null;

        } catch (Exception e) {
            tctRebuildStatus = status + e.toString();
        }

        return tctRebuildStatus;
    }

    public void getDbidSchemeCodeMaps(int start, Integer end, boolean draftOnly, Writer writer) throws SQLException, IOException {
        StringJoiner sql = new StringJoiner("\n")
            .add("SELECT c.dbid, s.id, c.code")
            .add("FROM concept c")
            .add("JOIN concept s ON s.dbid = c.scheme")
            .add("WHERE c.dbid >= ?")
            .add("AND c.code IS NOT NULL");

        if (end != null) sql.add("AND c.dbid <= ?");
        if (draftOnly) sql.add("AND c.draft = true");

        sql.add("ORDER BY c.dbid");

        try (Connection conn = ConnectionPool.getInstance().pop();
             PreparedStatement stmt  = conn.prepareStatement(sql.toString())) {
            stmt.setInt(1, start);
            if (end != null)
                stmt.setInt(2, end);

            try (ResultSet rs = stmt.executeQuery()) {
                writer.write("dbid\tscheme\tcode\n");
                int flush = 0;
                while (rs.next()) {
                    writer.write(rs.getInt("dbid") + "\t" + rs.getString("id") + "\t" + rs.getString("code") + "\n");

                    if (flush++ % 1000 == 0)
                        writer.flush();
                }
                writer.flush();
            }
        }
    }
}
