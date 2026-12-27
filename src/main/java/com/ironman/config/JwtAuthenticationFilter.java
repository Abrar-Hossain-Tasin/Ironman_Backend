package com.ironman.config;

import com.ironman.service.PrincipalService;
import com.ironman.service.RightsService;
import com.ironman.service.SessionService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Finds out who sends a request. The sign-in, the account and what the person may do are read anew every time. */
@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {
  private final SessionService sessionService;
  private final RightsService rightsService;

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    String token = accessToken(request);
    if (token != null && !"OPTIONS".equalsIgnoreCase(request.getMethod())) {
      sessionService.signedIn(token).ifPresent(session -> {
        var signedIn = new UsernamePasswordAuthenticationToken(session.getUser(), null, List.of());
        signedIn.setDetails(new PrincipalService.SignedIn(session.getId(), rightsService.of(session.getUser())));
        SecurityContextHolder.getContext().setAuthentication(signedIn);
      });
    }
    filterChain.doFilter(request, response);
  }

  private String accessToken(HttpServletRequest request) {
    String header = request.getHeader("Authorization");
    if (header != null && header.startsWith("Bearer ")) {
      return header.substring(7);
    }
    Cookie[] cookies = request.getCookies();
    if (cookies == null) return null;
    for (Cookie cookie : cookies) {
      if (AuthCookieService.ACCESS_COOKIE.equals(cookie.getName())
          && cookie.getValue() != null
          && !cookie.getValue().isBlank()) {
        return cookie.getValue();
      }
    }
    return null;
  }
}
