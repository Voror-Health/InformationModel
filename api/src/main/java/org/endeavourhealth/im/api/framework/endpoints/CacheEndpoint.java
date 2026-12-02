package org.endeavourhealth.im.api.framework.endpoints;

import jakarta.annotation.security.PermitAll;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import org.endeavourhealth.common.cache.CacheManager;
import org.endeavourhealth.im.api.framework.AbstractEndpoint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Jakarta port of {@code org.endeavourhealth.coreui.endpoints.CacheEndpoint} (common/api), which the original
 * mounted on {@code /api} (package {@code org.endeavourhealth.coreui.endpoints}). Lists / clears the caches
 * registered with the common {@code CacheManager} (here: the scheme code prefix cache).
 */
@Path("/cache")
public final class CacheEndpoint extends AbstractEndpoint {
    private static final Logger LOG = LoggerFactory.getLogger(CacheEndpoint.class);

    @GET
    @Produces(MediaType.TEXT_PLAIN)
    @Path("/list")
    @PermitAll
    public Response listCache(@Context SecurityContext sc) throws Exception {

        super.setLogbackMarkers(sc);

        String result = CacheManager.listCaches();

        clearLogbackMarkers();

        return Response
                .ok(result)
                .build();
    }

    @DELETE
    @Produces(MediaType.TEXT_PLAIN)
    @Path("/clear")
    @PermitAll
    public Response clearCache(@Context SecurityContext sc) throws Exception {

        super.setLogbackMarkers(sc);

        CacheManager.clearCaches();
        LOG.info("Cache manager caches cleared");

        clearLogbackMarkers();

        return Response
                .ok("OK")
                .build();
    }
}
