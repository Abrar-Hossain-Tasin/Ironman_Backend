package com.ironman.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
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
@Slf4j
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
  private final int serversInFront;

  public AuthRateLimitFilter(@Value("${app.auth.servers-in-front}") int serversInFront) {
    this.serversInFront = serversInFront;
  }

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

    Duration wait = hits.addUnless(clientAddress(request) + "|" + path, limit);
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

  /**
   * Every server in front of the backend adds the address that it sees at the end of X-Forwarded-For. What stands before
   * that was written by the client, and anybody can invent it.
   */
  private String clientAddress(HttpServletRequest request) {
    if (serversInFront == 0) {
      return request.getRemoteAddr();
    }
    var passed = Collections.list(request.getHeaders("X-Forwarded-For")).stream()
        .flatMap(line -> Arrays.stream(line.split(","))).map(String::trim).filter(entry -> !entry.isEmpty()).toList();
    if (passed.size() < serversInFront) {
      log.warn("SERVERS_IN_FRONT is {}, but only {} addresses came along", serversInFront, passed.size());
      return passed.isEmpty() ? request.getRemoteAddr() : passed.get(0);
    }
    return passed.get(passed.size() - serversInFront);
  }
}
