package org.voror.auth.casdoor;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequestWrapper;
import org.apache.catalina.connector.Request;
import org.apache.catalina.connector.Response;
import org.apache.catalina.valves.ValveBase;

import java.io.IOException;
import java.security.Principal;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * TEST STAND-IN for the real Casdoor valve (same class name, so the webapp's real META-INF/context.xml loads it in
 * the embedded Tomcat). Instead of validating a Casdoor token it takes the user from {@code X-Test-User} and the
 * roles from {@code X-Test-Roles}, or both from {@code Authorization: Bearer test:<user>:<role,role>} (what IMClient
 * sends in {@code IMClientTomcat11Test}). Otherwise it behaves like the real valve (voror/casdoor-tomcat-valve):
 * <ul>
 *     <li>reads {@code protected_paths} and {@code required_roles} from the webapp's context-params
 *     ({@code Context.findParameter});</li>
 *     <li>401 on a protected path without a user; public paths pass through;</li>
 *     <li>wraps the request ({@code Request.setRequest}) to expose the principal and roles;</li>
 *     <li>checks {@code required_roles} on {@code /api/} and {@code /machine-api/} only (403).</li>
 * </ul>
 */
public class CasdoorAuthenticatorValve extends ValveBase {

    private Set<String> param(String name) {
        String value = ((org.apache.catalina.Context) getContainer()).findParameter(name);
        return value == null ? Set.of() : Arrays.stream(value.split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toSet());
    }

    @Override
    public void invoke(Request request, Response response) throws IOException, ServletException {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        boolean isProtected = param("protected_paths").stream().anyMatch(path::startsWith);

        String testUser = request.getHeader("X-Test-User");
        String rolesHeader = request.getHeader("X-Test-Roles");
        // IMClient sends a bearer token, not the X-Test-* headers: "Authorization: Bearer test:<user>:<role,role>"
        String authorization = request.getHeader("Authorization");
        if (testUser == null && authorization != null && authorization.startsWith("Bearer test:")) {
            String[] parts = authorization.substring("Bearer test:".length()).split(":", 2);
            testUser = parts[0];
            rolesHeader = parts.length > 1 ? parts[1] : "";
        }
        final String user = testUser;
        if (user == null) {
            if (isProtected) {
                response.sendError(401, "Missing or invalid Authorization header");
                return;
            }
            getNext().invoke(request, response);
            return;
        }

        Set<String> roles = rolesHeader == null ? Set.of()
                : Arrays.stream(rolesHeader.split(",")).map(String::trim).collect(Collectors.toSet());
        Principal principal = () -> user;

        request.setRequest(new HttpServletRequestWrapper(request.getRequest()) {
            @Override
            public Principal getUserPrincipal() {
                return principal;
            }

            @Override
            public String getRemoteUser() {
                return user;
            }

            @Override
            public boolean isUserInRole(String role) {
                return roles.contains(role);
            }
        });

        if ((path.startsWith("/api/") || path.startsWith("/machine-api/"))
                && param("required_roles").stream().noneMatch(roles::contains)) {
            response.sendError(403, "Access denied: insufficient roles");
            return;
        }
        getNext().invoke(request, response);
    }
}
