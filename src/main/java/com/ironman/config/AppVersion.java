package com.ironman.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * The app says with every request which version it is. A version that no longer fits gets "please update" instead of
 * wrong answers. What a delivery man has done is always taken, because the clothes and the money are already with him.
 */
@Component
public class AppVersion extends OncePerRequestFilter {
  public static final String HEADER = "X-App-Version";
  private static final String VERSION = "\\d{1,4}(\\.\\d{1,4}){0,2}";

  private final int[] oldest;

  public AppVersion(@Value("${app.oldest-app-version}") String oldest) {
    this.oldest = numbers(oldest);
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    String path = request.getServletPath();
    return request.getHeader(HEADER) == null || request.getMethod().equals("OPTIONS")
        || path.startsWith("/api/v1/auth/app/") && !path.endsWith("/login") && !path.endsWith("/register")
        || path.startsWith("/api/v1/delivery/stops/") && request.getMethod().equals("POST");
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String version = clean(request.getHeader(HEADER));
    if (version != null && Arrays.compare(numbers(version), oldest) < 0) {
      response.setStatus(426);
      response.setContentType("application/problem+json");
      response.getWriter().write("{\"title\":\"Update needed\",\"status\":426,"
          + "\"detail\":\"This version of the app is too old. Please update it.\"}");
      return;
    }
    chain.doFilter(request, response);
  }

  /** Only what looks like a version, because it is saved and shown. */
  public static String clean(String version) {
    return version != null && version.matches(VERSION) ? version : null;
  }

  private static int[] numbers(String version) {
    int[] numbers = new int[3];
    String[] parts = version.split("\\.");
    for (int i = 0; i < parts.length && i < 3; i++) {
      numbers[i] = Integer.parseInt(parts[i]);
    }
    return numbers;
  }
}
