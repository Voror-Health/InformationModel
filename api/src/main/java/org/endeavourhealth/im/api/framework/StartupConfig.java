package org.endeavourhealth.im.api.framework;

import com.mysql.cj.jdbc.AbandonedConnectionCleanupThread;
import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;
import org.endeavourhealth.common.config.ConfigManager;
import org.endeavourhealth.common.config.ConfigManagerException;
import org.endeavourhealth.common.utility.MetricsHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Jakarta port of {@code org.endeavourhealth.coreui.framework.StartupConfig} (common/api).
 *
 * <p>Same start-up (ConfigManager for the web.xml {@code app_id}, Graphite heartbeat) and the same
 * shutdown-hook registry, which the IM {@code ConnectionPool} uses to close its Hikari pool. The original also
 * shut down common core's {@code ConnectionManager} and user-manager {@code CacheManager}; the Information
 * Model never used either (they were only on its classpath through common/api), so those calls are gone with
 * that dependency.</p>
 */
public final class StartupConfig implements ServletContextListener {
    private static final Logger LOG = LoggerFactory.getLogger(StartupConfig.class);

    private static final Map<String, ContextShutdownHook> shutdownHooks = new LinkedHashMap<>();

    public static void registerShutdownHook(String name, ContextShutdownHook hook) {
        synchronized (shutdownHooks) {
            if (shutdownHooks.containsKey(name))
                throw new IllegalArgumentException("A hook with name " + name + " has already been registered");

            shutdownHooks.put(name, hook);
        }
        LOG.trace("Registered shutdown hook [" + name + "]");
    }

    @Override
    public void contextInitialized(ServletContextEvent contextEvent) {
        LOG.trace("Attempt to get config id from context");
        String configId = contextEvent.getServletContext().getInitParameter("app_id");
        if (configId == null || configId.isEmpty()) {
            LOG.warn("Application id (app_id) not set in context file (web.xml), reverting to 'default'");
            configId = "default";
        }

        LOG.trace("Initializing configuration manager for app ID [" + configId + "]");
        try {
            ConfigManager.Initialize(configId);
        } catch (ConfigManagerException e) {
            LOG.error(e.getMessage());
        }
        LOG.trace("Configuration manager initialized");

        //now we've set our app name, we can start our heartbeat reporting to Graphite
        MetricsHelper.startHeartbeat();
        LOG.trace("Heartbeat metric started");
    }

    @Override
    public void contextDestroyed(ServletContextEvent contextEvent) {
        LOG.trace("Shutting down...");

        cleanupShutdownHooks();
        cleanupJDBCDrivers();

        // Cleanup logback last
        cleanupConfigManagerLogback();

        // Only use console from this point
        System.out.println("...Shutdown done.");
    }

    private void cleanupShutdownHooks() {
        Map<String, ContextShutdownHook> hooks;
        synchronized (shutdownHooks) {
            hooks = new LinkedHashMap<>(shutdownHooks);
            shutdownHooks.clear();
        }
        for (Map.Entry<String, ContextShutdownHook> entry : hooks.entrySet()) {
            LOG.trace("\tShutting down hook [" + entry.getKey() + "]");
            try {
                entry.getValue().contextShutdown();
            } catch (Exception e) {
                LOG.error("Shutdown hook [{}] failed", entry.getKey(), e);
            }
        }
    }

    private void cleanupJDBCDrivers() {
        LOG.trace("Cleaning up JDBC drivers...");

        LOG.info("Calling MySQL AbandonedConnectionCleanupThread shutdown");
        AbandonedConnectionCleanupThread.checkedShutdown();

        ClassLoader cl = Thread.currentThread().getContextClassLoader();

        Enumeration<Driver> drivers = DriverManager.getDrivers();
        while (drivers.hasMoreElements()) {
            Driver driver = drivers.nextElement();

            if (driver.getClass().getClassLoader() == cl) {
                try {
                    LOG.info("Deregistering JDBC driver {}", driver);
                    DriverManager.deregisterDriver(driver);
                } catch (SQLException ex) {
                    LOG.error("Error deregistering JDBC driver {}", driver, ex);
                }
            } else {
                LOG.trace("Not deregistering JDBC driver {} as it does not belong to this webapp's ClassLoader", driver);
            }
        }
    }

    private void cleanupConfigManagerLogback() {
        System.out.println("Cleaning up ConfigManager/Logback...");
        ConfigManager.shutdownLogback();
        System.out.println("ConfigManager/Logback cleanup done.");
    }
}
