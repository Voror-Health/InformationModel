package org.endeavourhealth.im.api.security;

import jakarta.ws.rs.core.SecurityContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.UUID;

/**
 * Jakarta / Casdoor replacement for {@code org.endeavourhealth.common.security.SecurityUtils} (javax, Keycloak).
 * Copied from vhp-messaging-api.
 *
 * <p>The {@code CasdoorAuthenticatorValve} wraps the request so that {@link SecurityContext#getUserPrincipal()}
 * is the Casdoor user and {@link SecurityContext#isUserInRole(String)} checks the token's roles.</p>
 */
public final class SecurityUtils {

    private static final Logger LOG = LoggerFactory.getLogger(SecurityUtils.class);

    private SecurityUtils() {
    }

    /**
     * The current user's ID as a UUID, as the Keycloak version returned. Casdoor principals are user names, so
     * a stable name-based (type 3) UUID is derived when the name is not already a UUID.
     */
    public static UUID getCurrentUserId(SecurityContext sc) {
        String name = getCurrentUserName(sc);
        if (name == null) {
            LOG.warn("Something appears to be wrong with the security configuration, no user principal in SecurityContext.");
            return null;
        }
        return toUuid(name);
    }

    /** The raw principal name supplied by Casdoor (the Casdoor user name). */
    public static String getCurrentUserName(SecurityContext sc) {
        if (sc == null) {
            return null;
        }
        Principal principal = sc.getUserPrincipal();
        return principal == null ? null : principal.getName();
    }

    static UUID toUuid(String name) {
        try {
            return UUID.fromString(name);
        } catch (IllegalArgumentException ex) {
            return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
        }
    }
}
