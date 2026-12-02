package org.endeavourhealth.im.api.framework.endpoints;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import org.endeavourhealth.common.config.ConfigManager;
import org.endeavourhealth.im.api.framework.AbstractEndpoint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Jakarta port of {@code org.endeavourhealth.coreui.endpoints.ConfigEndpoint} (common/api), which the original
 * mounted on {@code /api}. Unchanged behaviour: returns the {@code api} config row of the given app id, and this
 * app's {@code appMenu} row.
 */
@Path("/config")
public final class ConfigEndpoint extends AbstractEndpoint {
    private static final Logger LOG = LoggerFactory.getLogger(ConfigEndpoint.class);

    @GET
    @Produces(MediaType.TEXT_PLAIN)
    @Consumes(MediaType.TEXT_PLAIN)
    @Path("/api")
    public Response getApi(@Context SecurityContext sc, @QueryParam("api") String api) throws Exception {
        LOG.debug("Getting address for API [" + api + "]");

        String result = ConfigManager.getConfiguration("api", api);

        return Response
                .ok()
                .entity(result)
                .build();
    }

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @Consumes(MediaType.APPLICATION_JSON)
    @Path("/appMenu")
    public Response getAppMenu(@Context SecurityContext sc) throws Exception {
        LOG.debug("Getting app menu config");

        String result = ConfigManager.getConfiguration("appMenu");

        return Response
                .ok()
                .entity(result)
                .build();
    }
}
