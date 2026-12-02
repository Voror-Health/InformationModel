package org.endeavourhealth.im.dal;

import com.fasterxml.jackson.databind.JsonNode;

/** Gives tests in other packages access to ConnectionPool's package-private test hooks. */
public final class TestConnectionPools {

    // a ConnectionPool registers a named shutdown hook, so only one can be built per JVM: the MySQL test classes
    // (MySql84IntegrationTest, IMClientMySql84IntegrationTest) share it
    private static ConnectionPool built;
    private static JsonNode builtFor;

    private TestConnectionPools() {
    }

    /** Builds a pool from a {@code database} config row (url, username, password, ...), as the app does. */
    public static synchronized void use(JsonNode databaseConfig) throws Exception {
        if (built == null) {
            built = new ConnectionPool(databaseConfig);
            builtFor = databaseConfig;
        } else if (!builtFor.equals(databaseConfig)) {
            throw new IllegalStateException("a test pool for another database was already built in this JVM");
        }
        ConnectionPool.setInstanceForTests(built);
    }

    /** No pool: the next DAL call tries the config DB again (unreachable in tests) and fails. */
    public static void clear() {
        ConnectionPool.setInstanceForTests(null);
    }
}
