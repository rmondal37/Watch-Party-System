package com.watchparty.service.api;

import com.watchparty.common.AuthTokens;
import com.watchparty.common.AuthUser;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;

/** Every {@code /api/**} call except login needs {@code Authorization: Bearer <token>}. */
@Component
public class AuthFilter extends OncePerRequestFilter {
    public static final String ATTR = "authUser";

    private final AuthTokens tokens;

    public AuthFilter(AuthTokens tokens) {
        this.tokens = tokens;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !path.startsWith("/api/") || path.equals("/api/auth/login") || "OPTIONS".equals(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Optional<AuthUser> user = tokens.verify(request.getHeader("Authorization"));
        if (user.isEmpty()) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json");
            response.getWriter().write("{\"code\":\"UNAUTHENTICATED\",\"message\":\"Please log in\"}");
            return;
        }
        request.setAttribute(ATTR, user.get());
        chain.doFilter(request, response);
    }
}
