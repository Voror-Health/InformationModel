package org.endeavourhealth.common.config;

import org.endeavourhealth.common.config.dataAccess.DataAccessLayer;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Test-only: points the (unchanged) Endeavour ConfigManager at an in-memory set of config rows instead of the
 * config DB, through its package-private {@code _dataAccessLayer}. Rows are keyed by config_id; app_id is ignored.
 */
public final class TestConfigManager {
    private TestConfigManager() {
    }

    public static void use(Map<String, String> rows) {
        ConfigManager._dataAccessLayer = new MapDal(new HashMap<>(rows));
    }

    private static final class MapDal implements DataAccessLayer {
        private final Map<String, String> rows;

        MapDal(Map<String, String> rows) {
            this.rows = rows;
        }

        @Override public void initialize() { }
        @Override public String getConfiguration(String configId, String appIdParam) { return rows.get(configId); }
        @Override public boolean setConfiguration(String configId, String appIdParam, String data, boolean createIfNecessary) { rows.put(configId, data); return true; }
        @Override public Map<String, String> getConfigurations(String appIdParam) { return Collections.unmodifiableMap(rows); }
        @Override public Set<String> getAppIds() { return Collections.singleton("IMv2Receiver"); }
        @Override public boolean deleteConfiguration(String configId, String appIdParam) { return rows.remove(configId) != null; }
        @Override public List<ConfigHistory> getConfigurationHistory(String configId, String appIdParam) { return Collections.emptyList(); }
    }
}
