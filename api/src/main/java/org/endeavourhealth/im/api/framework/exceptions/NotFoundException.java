package org.endeavourhealth.im.api.framework.exceptions;


import jakarta.ws.rs.core.Response;

public class NotFoundException extends MappedException {
    public NotFoundException() {
        super();
    }

    public NotFoundException(String message) {
        super(message);
    }

    @Override
    public Response.Status getResponseStatus() {
        return Response.Status.NOT_FOUND;
    }
}