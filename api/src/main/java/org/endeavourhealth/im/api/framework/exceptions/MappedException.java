package org.endeavourhealth.im.api.framework.exceptions;

import jakarta.ws.rs.core.Response;

/**
 * Jakarta copy of {@code org.endeavourhealth.coreui.framework.exceptions.MappedException} (common/api).
 */
public abstract class MappedException extends Exception {
    public MappedException() {
        super();
    }

    public MappedException(String message) {
        super(message);
    }

    public abstract Response.Status getResponseStatus();
}
