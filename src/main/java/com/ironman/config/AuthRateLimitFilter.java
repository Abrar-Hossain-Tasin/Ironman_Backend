package com.ironman.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Self-contained sliding-window rate limiter for the addresses that work without a sign-in. Keyed by
 * client IP + endpoint so credential-stuffing on /auth/login doesn't blow through /auth/register's
 * budget and vice versa. Uses an in-memory map — fine for a single-instance deployment.
 *
 * <p>The limits for one account, one phone number and one order number are counted where they are
 * used (AuthService, AuthCodeService, OrderService), because an IP address can be changed.
 */
@Component
@Order(0)
public class AuthRateLimitFilter extends OncePerRequestFilter {
  private static final String TRACKING = "/api/v1/tracking/";
  // path → max attempts per minute per IP. Anything not in this map is not
  // rate-limited by this filter.
  private static final Map<String, Integer> LIMITS = Map.of(
      TRACKING, 20,
      "/api/v1/auth/login", 10,
      "/api/v1/auth/app/login", 10,
      "/api/v1/auth/app/register", 5,
      "/api/v1/auth/phone-code", 3,
      "/api/v1/auth/register", 5,
      "/api/v1/auth/forgot-password", 3,
      "/api/v1/auth/send-verification", 3,
      "/api/v1/auth/reset-password", 5,
      "/api/v1/auth/verify-email", 10
  );

  private final RecentCounts hits = new RecentCounts(Duration.ofMinutes(1));

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    // Not getRequestURI: there "login" could be written "%6Cogin", and would not be counted.
    String address = request.getServletPath();
    boolean tracking = address.startsWith(TRACKING);
    String path = tracking ? TRACKING : address;
    Integer limit = LIMITS.get(path);
    if (limit == null || !(tracking ? "GET" : "POST").equalsIgnoreCase(request.getMethod())) {
      chain.doFilter(request, response);
      return;
    }

    Duration wait = hits.addUnless(clientIp(request) + "|" + path, limit);
    if (!wait.isZero()) {
      long retryAfter = Math.max(1, wait.toSeconds());
      response.setStatus(429);
      response.setHeader("Retry-After", String.valueOf(retryAfter));
      response.setContentType("application/json");
      response.getWriter().write(
          "{\"title\":\"Too Many Requests\",\"status\":429,"
              + "\"detail\":\"Too many attempts. Please wait " + retryAfter
              + " seconds and try again.\"}");
      return;
    }
    chain.doFilter(request, response);
  }

  /** Honours X-Forwarded-For when the app sits behind a reverse proxy. */
  private static String clientIp(HttpServletRequest request) {
    String xff = request.getHeader("X-Forwarded-For");
    if (xff != null && !xff.isBlank()) {
      int comma = xff.indexOf(',');
      return (comma > 0 ? xff.substring(0, comma) : xff).trim();
    }
    String real = request.getHeader("X-Real-IP");
    if (real != null && !real.isBlank()) {
      return real.trim();
    }
    return request.getRemoteAddr();
  }
}
