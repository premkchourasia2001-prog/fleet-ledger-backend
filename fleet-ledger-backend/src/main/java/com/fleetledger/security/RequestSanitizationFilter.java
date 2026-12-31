package com.fleetledger.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

@Component
public class RequestSanitizationFilter extends OncePerRequestFilter {

    private static final long MAX_NON_MULTIPART_BYTES = 1_048_576L; // 1 MB JSON/form guard
    private static final int MAX_HEADER_LENGTH = 4096;

    private static final List<Pattern> SUSPICIOUS_QUERY_PATTERNS = List.of(
            Pattern.compile("(?i)<\\s*script\\b"),
            Pattern.compile("(?i)javascript\\s*:"),
            Pattern.compile("(?i)on(load|error|click|mouseover)\\s*="),
            Pattern.compile("(?i)(\\.\\./|\\.\\.\\\\|%2e%2e|%00|\\x00)")
    );

    private final ObjectMapper objectMapper;

    public RequestSanitizationFilter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return true;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String uri = request.getRequestURI();
        String query = request.getQueryString();

        if (containsNullOrTraversal(uri) || (query != null && isSuspiciousQuery(query))) {
            reject(response, HttpServletResponse.SC_BAD_REQUEST, "Malformed or unsafe request");
            return;
        }

        // Guard header sizes, null bytes, and CRLF smuggling across multi-value headers
        Enumeration<String> headerNames = request.getHeaderNames();
        if (headerNames != null) {
            while (headerNames.hasMoreElements()) {
                String name = headerNames.nextElement();
                Enumeration<String> values = request.getHeaders(name);
                if (values != null) {
                    while (values.hasMoreElements()) {
                        String value = values.nextElement();
                        if (value != null && (value.length() > MAX_HEADER_LENGTH
                                || value.indexOf('\0') >= 0
                                || value.indexOf('\r') >= 0
                                || value.indexOf('\n') >= 0)) {
                            reject(response, HttpServletResponse.SC_BAD_REQUEST, "Invalid request header");
                            return;
                        }
                    }
                }
            }
        }

        String method = request.getMethod();
        boolean writesBody = HttpMethod.POST.matches(method)
                || HttpMethod.PUT.matches(method)
                || HttpMethod.PATCH.matches(method);

        if (writesBody) {
            String contentType = request.getContentType();
            String lowerCt = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
            boolean isMultipart = lowerCt.startsWith(MediaType.MULTIPART_FORM_DATA_VALUE);
            boolean isForm = lowerCt.startsWith(MediaType.APPLICATION_FORM_URLENCODED_VALUE);

            long contentLength = request.getContentLengthLong();
            if (!isMultipart && contentLength > MAX_NON_MULTIPART_BYTES) {
                reject(response, HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE, "Payload too large");
                return;
            }

            // Enforce JSON/form/multipart Content-Type on API write routes (excluding webhooks)
            if (uri != null
                    && uri.startsWith("/api/")
                    && !uri.startsWith("/api/webhooks/")
                    && !isMultipart
                    && !isForm
                    && contentLength > 0
                    && !lowerCt.contains("json")) {
                reject(response, HttpServletResponse.SC_UNSUPPORTED_MEDIA_TYPE, "Unsupported Content-Type");
                return;
            }
        }

        filterChain.doFilter(request, response);
    }

    private boolean containsNullOrTraversal(String raw) {
        if (raw == null) {
            return false;
        }
        String lower = raw.toLowerCase(Locale.ROOT);
        return raw.indexOf('\0') >= 0
                || lower.contains("%00")
                || lower.contains("../")
                || lower.contains("..\\")
                || lower.contains("%2e%2e");
    }

    private boolean isSuspiciousQuery(String query) {
        for (Pattern pattern : SUSPICIOUS_QUERY_PATTERNS) {
            if (pattern.matcher(query).find()) {
                return true;
            }
        }
        return false;
    }

    private void reject(HttpServletResponse response, int status, String message) throws IOException {
        if (response.isCommitted()) {
            return;
        }
        response.setStatus(status);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), Map.of("error", message));
    }
}