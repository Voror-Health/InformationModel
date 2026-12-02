package org.endeavourhealth.im.api.framework;

import jakarta.ws.rs.core.SecurityContext;
import org.endeavourhealth.im.api.security.SecurityUtils;
import org.slf4j.MDC;

import java.util.UUID;

/**
 * Jakarta port of {@code org.endeavourhealth.coreui.endpoints.AbstractEndpoint} (common/api), limited to the
 * members the Information Model uses (the logback MDC marker; {@code BaseExceptionMapper} clears it).
 */
public abstract class AbstractEndpoint {

    private static final String MDC_MARKER_UUID = "UserUuid";

    /**
     * used to set LogBack to include the user UUID in all logging
     */
    protected void setLogbackMarkers(SecurityContext sc) {
        UUID userUuid = SecurityUtils.getCurrentUserId(sc);
        if (userUuid != null) {
            MDC.put(MDC_MARKER_UUID, userUuid.toString());
        }
    }

    public static void clearLogbackMarkers() {
        MDC.remove(MDC_MARKER_UUID);
    }
}
