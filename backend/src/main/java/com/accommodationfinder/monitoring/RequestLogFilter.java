package com.accommodationfinder.monitoring;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.UUID;

/**
 * One log line per API request, and an id that ties together everything logged while
 * handling it. The id is also returned as {@code X-Request-Id}, so "it broke, the code was
 * 3f2a..." is enough to find the stack trace.
 *
 * Query strings and bodies are left out on purpose: they hold searches, names and messages.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLogFilter extends OncePerRequestFilter {

    public static final String REQUEST_ID = "requestId";

    private static final Logger log = LoggerFactory.getLogger(RequestLogFilter.class);

    private final long slowMillis;

    public RequestLogFilter(@Value("${app.monitoring.slow-request:1s}") Duration slowRequest) {
        this.slowMillis = slowRequest.toMillis();
    }

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain) throws ServletException, IOException {
        String id = UUID.randomUUID().toString().substring(0, 8);
        long start = System.nanoTime();
        MDC.put(REQUEST_ID, id);
        response.setHeader("X-Request-Id", id);
        try {
            filterChain.doFilter(request, response);
        } finally {
            long millis = (System.nanoTime() - start) / 1_000_000;
            if (millis >= slowMillis) {
                log.warn("SLOW {} {} {} {}ms", request.getMethod(), request.getRequestURI(), response.getStatus(), millis);
            } else {
                log.info("{} {} {} {}ms", request.getMethod(), request.getRequestURI(), response.getStatus(), millis);
            }
            MDC.remove(REQUEST_ID);
        }
    }
}
