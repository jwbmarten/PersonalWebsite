package com.jake.api.memorycard;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Guards {@code /internal/**}, Memorycard's API (memorycard-design.md §8). No spring-security.
 *
 * <ul>
 *   <li>Without a configured {@code MEMORYCARD_INGEST_TOKEN} (or with one shorter than
 *       {@value #MIN_TOKEN_LENGTH} characters) every internal path answers 404, as if it did not
 *       exist. Production stays in that state until the token is deliberately added.</li>
 *   <li>A request that came through a proxy also gets 404 (D26 notes). Caddy adds
 *       {@code X-Forwarded-For} to everything it proxies, and Cloudflare adds
 *       {@code CF-Connecting-IP}, so these endpoints are unreachable from the public site even if
 *       a path variant slipped past Caddy's own block. Memorycard calls the API directly.</li>
 *   <li>A missing or wrong bearer token gets 401 with no detail. Tokens are compared as SHA-256
 *       digests with {@link MessageDigest#isEqual}, in constant time.</li>
 * </ul>
 *
 * The token is never logged.
 */
@Component
public class InternalTokenFilter extends OncePerRequestFilter {

    static final int MIN_TOKEN_LENGTH = 32;

    static final List<String> PROXY_HEADERS = List.of(
            "X-Forwarded-For", "X-Forwarded-Host", "X-Forwarded-Proto", "Forwarded", "CF-Connecting-IP", "CF-Ray");

    private static final Logger log = LoggerFactory.getLogger(InternalTokenFilter.class);
    private static final String BEARER = "Bearer ";

    private final byte[] tokenDigest;
    private final UrlPathHelper paths = new UrlPathHelper();

    public InternalTokenFilter(@Value("${MEMORYCARD_INGEST_TOKEN:}") String token) {
        String trimmed = token == null ? "" : token.strip();
        if (trimmed.isEmpty()) {
            tokenDigest = null;
        } else if (trimmed.length() < MIN_TOKEN_LENGTH) {
            log.warn("MEMORYCARD_INGEST_TOKEN is shorter than {} characters: the internal API stays disabled",
                    MIN_TOKEN_LENGTH);
            tokenDigest = null;
        } else {
            tokenDigest = sha256(trimmed);
        }
    }

    /** Whether the internal API is enabled, i.e. a usable token is configured. */
    public boolean enabled() {
        return tokenDigest != null;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !isInternalPath(paths.getPathWithinApplication(request));
    }

    /** {@code /internal} and everything below it, ignoring case and repeated slashes. */
    static boolean isInternalPath(String path) {
        String normalized = path.replaceAll("/{2,}", "/").toLowerCase(Locale.ROOT);
        return normalized.equals("/internal") || normalized.startsWith("/internal/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (tokenDigest == null || PROXY_HEADERS.stream().anyMatch(name -> request.getHeader(name) != null)) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        boolean valid = authorization != null
                && authorization.regionMatches(true, 0, BEARER, 0, BEARER.length())
                && MessageDigest.isEqual(tokenDigest, sha256(authorization.substring(BEARER.length()).strip()));
        if (!valid) {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }
        chain.doFilter(request, response);
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }
}
