package org.endeavourhealth.im.api.framework;

/**
 * Copy of {@code org.endeavourhealth.coreui.framework.ContextShutdownHook} (common/api), which can't be used
 * on Tomcat 11 because the rest of common/api is javax-based.
 */
public interface ContextShutdownHook {
    void contextShutdown();
}
