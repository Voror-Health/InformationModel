package org.endeavourhealth.im.api.framework;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

/**
 * Replaces the per-servlet {@code <security-constraint>/<auth-constraint>} entries of the original web.xml,
 * which Keycloak enforced: {@code /api/*} needed {@code information-model:api}, {@code /management/*}
 * {@code information-model:management} and {@code /client/*} {@code information-model:client}.
 *
 * <p>The Casdoor valve authenticates the token and wraps the request (principal + {@code isUserInRole}), but it
 * only checks roles on {@code /api/} and {@code /machine-api/}, with a single role list for the whole webapp.
 * This filter is mapped once per servlet in web.xml with that servlet's role list (init-param {@code roles},
 * comma separated; the user needs any one of them):</p>
 * <ul>
 *     <li>no authenticated user: 401. Normally the valve has already answered 401, but valve builds from before
 *     2026-11-16 ignore the webapp's {@code protected_paths} and would let {@code /client/*} and
 *     {@code /management/*} through unauthenticated; this closes that gap.</li>
 *     <li>authenticated but none of the roles: 403, as the Keycloak auth-constraint did.</li>
 * </ul>
 */
public class PathRoleFilter implements Filter {
    private static final Logger LOG = LoggerFactory.getLogger(PathRoleFilter.class);

    private List<String> roles;

    @Override
    public void init(FilterConfig filterConfig) throws ServletException {
        String param = filterConfig.getInitParameter("roles");
        roles = param == null ? List.of() : Arrays.stream(param.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        if (roles.isEmpty())
            throw new ServletException("PathRoleFilter '" + filterConfig.getFilterName() + "' has no roles init-param");
        LOG.info("PathRoleFilter '{}' requires one of {}", filterConfig.getFilterName(), roles);
    }

    @Override
    public void doFilter(ServletRequest servletRequest, ServletResponse servletResponse, FilterChain chain) throws IOException, ServletException {
        HttpServletRequest request = (HttpServletRequest) servletRequest;
        HttpServletResponse response = (HttpServletResponse) servletResponse;

        if (request.getUserPrincipal() == null) {
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Missing or invalid Authorization header");
            return;
        }

        for (String role : roles) {
            if (request.isUserInRole(role)) {
                chain.doFilter(request, response);
                return;
            }
        }

        LOG.warn("Role check failed: user={} lacks required role(s) {} for {}",
                request.getUserPrincipal().getName(), roles, request.getRequestURI());
        response.sendError(HttpServletResponse.SC_FORBIDDEN, "Access denied: insufficient roles");
    }

    @Override
    public void destroy() {
    }
}
