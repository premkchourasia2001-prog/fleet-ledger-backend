package com.fleetledger.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);
    private static final String BEARER_PREFIX = "Bearer ";
    private static final Set<String> SKIPPED_PATHS = Set.of(
            "/error",
            "/api/auth/login",
            "/api/auth/register",
            "/api/auth/register/verify",
            "/api/auth/otp/send",
            "/api/auth/otp/verify",
            "/api/webhooks/razorpay",
            "/api/webhooks/payments"
    );

    private final JwtUtil jwtUtil;

    public JwtAuthenticationFilter(JwtUtil jwtUtil) {
        this.jwtUtil = jwtUtil;
    }

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return true;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String path = request.getRequestURI();
        if (path == null) {
            return false;
        }
        String ctx = request.getContextPath();
        if (ctx != null && !ctx.isEmpty() && path.startsWith(ctx)) {
            path = path.substring(ctx.length());
        }
        return SKIPPED_PATHS.contains(path);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);

        if (header != null && hasBearerPrefix(header)) {
            String token = header.substring(BEARER_PREFIX.length()).trim();

            if (!token.isEmpty()) {
                if (SecurityContextHolder.getContext().getAuthentication() == null) {
                    try {
                        AuthenticatedUser principal = jwtUtil.parseToken(token);
                        if (isValidPrincipal(principal)) {
                            String roleName = normalizeRoleName(principal.role().name());
                            if (!roleName.isEmpty()) {
                                SimpleGrantedAuthority authority = new SimpleGrantedAuthority("ROLE_" + roleName);

                                UsernamePasswordAuthenticationToken auth =
                                        new UsernamePasswordAuthenticationToken(
                                                principal,
                                                null,
                                                List.of(authority)
                                        );
                                auth.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                                SecurityContextHolder.getContext().setAuthentication(auth);
                            } else {
                                log.warn("JWT rejected for {} {}: invalid role claim",
                                        request.getMethod(), request.getRequestURI());
                                SecurityContextHolder.clearContext();
                            }
                        } else {
                            log.warn("JWT rejected for {} {}: invalid principal claims",
                                    request.getMethod(), request.getRequestURI());
                            SecurityContextHolder.clearContext();
                        }
                    } catch (Exception ex) {
                        log.warn("JWT validation failed for {} {}: {} - {}",
                                request.getMethod(),
                                request.getRequestURI(),
                                ex.getClass().getSimpleName(),
                                ex.getMessage());
                        SecurityContextHolder.clearContext();
                    }
                }
            } else {
                SecurityContextHolder.clearContext();
            }
        } else if (header != null) {
            SecurityContextHolder.clearContext();
        }

        filterChain.doFilter(request, response);
    }

    private boolean hasBearerPrefix(String header) {
        return header.length() > BEARER_PREFIX.length()
                && header.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length());
    }

    private String normalizeRoleName(String rawRole) {
        if (rawRole == null) {
            return "";
        }
        String normalized = rawRole.trim().toUpperCase(Locale.ROOT);
        if (normalized.startsWith("ROLE_")) {
            normalized = normalized.substring(5);
        }
        return normalized.matches("[A-Z0-9_]+") ? normalized : "";
    }

    private boolean isValidPrincipal(AuthenticatedUser principal) {
        return principal != null
                && principal.userId() != null
                && principal.userId() > 0
                && principal.role() != null
                && principal.email() != null
                && !principal.email().isBlank();
    }
}