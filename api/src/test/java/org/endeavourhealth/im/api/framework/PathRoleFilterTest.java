package org.endeavourhealth.im.api.framework;

import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.security.Principal;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * PathRoleFilter on its own, including the case the smoke test can't reach: a request with no user. That happens
 * if the deployed valve ignores the webapp's protected_paths (builds from before 2026-11-16) and lets
 * /client/* or /management/* through unauthenticated.
 */
class PathRoleFilterTest {

    private static PathRoleFilter filter(String roles) throws ServletException {
        PathRoleFilter f = new PathRoleFilter();
        f.init(new FilterConfig() {
            public String getFilterName() {
                return "test";
            }

            public ServletContext getServletContext() {
                return null;
            }

            public String getInitParameter(String name) {
                return "roles".equals(name) ? roles : null;
            }

            public Enumeration<String> getInitParameterNames() {
                return Collections.emptyEnumeration();
            }
        });
        return f;
    }

    private static HttpServletRequest request(String user, Set<String> roles) {
        return (HttpServletRequest) Proxy.newProxyInstance(PathRoleFilterTest.class.getClassLoader(),
                new Class<?>[]{HttpServletRequest.class}, (p, m, a) -> switch (m.getName()) {
                    case "getUserPrincipal" -> user == null ? null : (Principal) () -> user;
                    case "isUserInRole" -> roles.contains((String) a[0]);
                    case "getRequestURI" -> "/client/Concept";
                    default -> null;
                });
    }

    private static HttpServletResponse response(AtomicInteger status) {
        return (HttpServletResponse) Proxy.newProxyInstance(PathRoleFilterTest.class.getClassLoader(),
                new Class<?>[]{HttpServletResponse.class}, (p, m, a) -> {
                    if (m.getName().equals("sendError"))
                        status.set((Integer) a[0]);
                    return null;
                });
    }

    private static int run(PathRoleFilter f, HttpServletRequest req, AtomicBoolean passed) throws Exception {
        AtomicInteger status = new AtomicInteger(200);
        FilterChain chain = (rq, rs) -> passed.set(true);
        f.doFilter(req, response(status), chain);
        return status.get();
    }

    @Test
    void noUserIs401() throws Exception {
        AtomicBoolean passed = new AtomicBoolean();
        assertEquals(401, run(filter("vhp_im_client"), request(null, Set.of()), passed));
        assertFalse(passed.get());
    }

    @Test
    void wrongRoleIs403() throws Exception {
        AtomicBoolean passed = new AtomicBoolean();
        assertEquals(403, run(filter("vhp_im_client"), request("u", Set.of("vhp_service")), passed));
        assertFalse(passed.get());
    }

    @Test
    void anyListedRolePasses() throws Exception {
        AtomicBoolean passed = new AtomicBoolean();
        assertEquals(200, run(filter(" vhp_im_client , vhp_im_api "), request("u", Set.of("vhp_im_api")), passed));
        assertTrue(passed.get());
    }

    @Test
    void missingRolesParamFailsStartup() {
        assertThrows(ServletException.class, () -> filter(null));
        assertThrows(ServletException.class, () -> filter(" , "));
    }
}
