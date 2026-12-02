package org.endeavourhealth.im.api.framework;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.endeavourhealth.common.cache.ObjectMapperPool;
import org.endeavourhealth.common.config.ConfigManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Jakarta port of {@code org.endeavourhealth.coreui.framework.CORSFilter} (common/api), unchanged otherwise:
 * adds the headers from the app's {@code cors} config row (if there is one) to every response, and echoes
 * the request's Origin only if it is listed in {@code Access-Control-Allow-Origin}.
 */
public class CORSFilter implements Filter {
    private static final Logger LOG = LoggerFactory.getLogger(CORSFilter.class);
    private static Map<String, String> _CORSConfig = null;

    @Override
    public void init(FilterConfig filterConfig) throws ServletException {
    }

    @Override
    public void doFilter(ServletRequest servletRequest, ServletResponse servletResponse, FilterChain filterChain) throws IOException, ServletException {
        HttpServletResponse httpResponse = (HttpServletResponse) servletResponse;

        for (Map.Entry<String, String> header : getCorsConfig().entrySet()) {
            if ("access-control-allow-origin".equals(header.getKey().toLowerCase())) {
                processAllowedOrigin(servletRequest, header.getValue(), httpResponse);
            } else
                httpResponse.addHeader(header.getKey(), header.getValue());
        }

        filterChain.doFilter(servletRequest, servletResponse);
    }

    private void processAllowedOrigin(ServletRequest servletRequest, String allowed, HttpServletResponse httpResponse) {
        HttpServletRequest httpRequest = (HttpServletRequest) servletRequest;
        String origin = httpRequest.getHeader("origin");
        if (origin == null || origin.isEmpty())
            return;

        if (allowed.toLowerCase().contains(origin.toLowerCase()))
            httpResponse.addHeader("Access-Control-Allow-Origin", origin);
    }

    @Override
    public void destroy() {
    }

    private Map<String, String> getCorsConfig() {
        if (_CORSConfig == null) {
            String corsJson = ConfigManager.getConfiguration("cors");
            if (corsJson != null)
                _CORSConfig = parseCorsConfigJson(corsJson);
            else
                return new HashMap<>();
        }
        return _CORSConfig;
    }

    private HashMap<String, String> parseCorsConfigJson(String corsJson) {
        HashMap<String, String> CORSConfig = new HashMap<>();
        try {
            JsonNode cors = ObjectMapperPool.getInstance().readTree(corsJson);
            Iterator<Map.Entry<String, JsonNode>> corsFields = cors.fields();
            while (corsFields.hasNext()) {
                Map.Entry<String, JsonNode> field = corsFields.next();
                CORSConfig.put(field.getKey(), field.getValue().asText());
            }
        } catch (IOException e) {
            LOG.error("Error getting cors configuration!", e);
            return CORSConfig;
        }
        return CORSConfig;
    }
}
