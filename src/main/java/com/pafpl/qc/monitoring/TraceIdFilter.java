package com.pafpl.qc.monitoring;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Gives every request a trace id (a UUID) and puts it, with the request's method and path, on every log line written
 * while that request runs — JSON fields trace.id, http.request.method and url.path (Elastic Common Schema names).
 * The id is sent back in the X-Trace-Id header. nginx creates the id and sends it (X-Trace-Id), so the web access log
 * and the backend log of one request share it; without a valid UUID from nginx a new one is made here.
 * The JWT filter adds user.name and organization.id once the user is known.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Trace-Id";
    public static final String TRACE_ID = "trace.id";
    private static final Pattern UUID_TEXT =
            Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String id = request.getHeader(HEADER);
        id = id != null && UUID_TEXT.matcher(id).matches() ? id.toLowerCase(java.util.Locale.ROOT) : UUID.randomUUID().toString();
        MDC.put(TRACE_ID, id);
        MDC.put("http.request.method", request.getMethod());
        MDC.put("url.path", request.getRequestURI());
        response.setHeader(HEADER, id);
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.clear();
        }
    }
}
