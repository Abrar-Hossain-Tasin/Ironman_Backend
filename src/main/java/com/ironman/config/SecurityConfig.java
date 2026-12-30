package com.ironman.config;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Arrays;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;

@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfig {

  @Value("${app.cors.allowed-origins}")
  private String allowedOrigins;

  /** The pages of the app say that they come from here. They show who they are with a token, never with cookies. */
  @Value("${app.cors.app-origins}")
  private List<String> appOrigins;

  // 1. REMOVED WebSecurityCustomizer ignoring() 
  // Bypassing the security chain also bypasses CORS headers. 
  // We handle "permiting" inside the filter chain instead.

  @Bean
  public SecurityFilterChain securityFilterChain(
          HttpSecurity http,
          JwtAuthenticationFilter jwtAuthenticationFilter,
          CsrfProtectionFilter csrfProtectionFilter,
          AuthRateLimitFilter authRateLimitFilter,
          AppVersion appVersion
  ) throws Exception {
    return http
            // 2. MUST BE FIRST: Enable CORS with the source defined below
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(session ->
                    session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                    // The error answer belongs to a request that was already checked. Without this
                    // line every 403 and 500 turned into a 401, and the website signed people out.
                    // The same for the end of a live map (ASYNC): it only finishes a stream that was allowed. Nobody can
                    // ask for it from outside. Refused, it broke the connection and wrote an error into the log.
                    .dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.ASYNC).permitAll()
                    // The addresses that work without a sign-in. Permitted here, so CORS headers are still
                    // applied. Who may use which of the others is said by @Needs, see RightsCheck.
                    .requestMatchers("/api/v1/health", "/api/v1/services/**", "/api/v1/tracking/**").permitAll()
                    .requestMatchers("/api/v1/auth/csrf", "/api/v1/auth/login", "/api/v1/auth/refresh",
                            "/api/v1/auth/logout", "/api/v1/auth/phone-code", "/api/v1/auth/register",
                            "/api/v1/auth/forgot-password", "/api/v1/auth/reset-password", "/api/v1/auth/app/**").permitAll()
                    .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/v1/payment-webhooks/**").permitAll()
                    // The phone of a delivery man in his pocket. It has a key of its own, see LocationService
                    .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/v1/location/by-key", "/api/v1/location/by-key/later", "/api/v1/location/by-key/blocked").permitAll()
                    // Allow preflight OPTIONS requests
                    .requestMatchers(org.springframework.http.HttpMethod.OPTIONS, "/**").permitAll()
                    .anyRequest().authenticated()
            )
            // Without an explicit AuthenticationEntryPoint Spring Security 6 falls back to
            // Http403ForbiddenEntryPoint, so an expired / missing token returns 403 instead of
            // 401, and the frontend never knows to refresh.  Return 401 so the client can
            // trigger the token-refresh flow correctly.
            .exceptionHandling(ex -> ex
                    .authenticationEntryPoint((request, response, authException) ->
                            response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Unauthorized"))
            )
            // Rate-limit auth endpoints before the JWT filter so we don't waste
            // crypto cycles on bots flooding the login route.
            .addFilterBefore(appVersion, UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(authRateLimitFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(csrfProtectionFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
            .build();
  }

  /** Prevent Spring Boot from auto-registering AuthRateLimitFilter as a global
   *  servlet filter — we add it explicitly to the SecurityFilterChain above so
   *  ordering relative to JwtAuthenticationFilter is deterministic. */
  @Bean
  public FilterRegistrationBean<AuthRateLimitFilter> authRateLimitRegistration(
          AuthRateLimitFilter filter) {
    var reg = new FilterRegistrationBean<>(filter);
    reg.setEnabled(false);
    return reg;
  }

  @Bean
  public FilterRegistrationBean<CsrfProtectionFilter> csrfFilterRegistration(
          CsrfProtectionFilter filter) {
    var reg = new FilterRegistrationBean<>(filter);
    reg.setEnabled(false);
    return reg;
  }

  @Bean
  public FilterRegistrationBean<AppVersion> appVersionRegistration(AppVersion filter) {
    var reg = new FilterRegistrationBean<>(filter);
    reg.setEnabled(false);
    return reg;
  }

  @Bean
  public CorsConfigurationSource corsConfigurationSource() {
    var configuration = new CorsConfiguration();

    // Comma-separated, trimmed. Supports glob patterns (e.g. https://ironman-frontend-*.vercel.app)
    // via setAllowedOriginPatterns so Vercel preview deployments work without redeploying the API.
    List<String> origins = Arrays.stream(allowedOrigins.split(","))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .toList();

    configuration.setAllowedOriginPatterns(origins);
    configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));

    // Standard headers plus any custom headers your frontend might send
    configuration.setAllowedHeaders(Arrays.asList(
            "Authorization",
            "Content-Type",
            "Accept",
            "X-Requested-With",
            "Cache-Control",
            AuthCookieService.CSRF_HEADER,
            AppVersion.HEADER
    ));

    // Expose the Retry-After header so the frontend can show "try again in N seconds"
    // when the AuthRateLimitFilter kicks in (otherwise the browser hides it).
    configuration.setExposedHeaders(Arrays.asList("Retry-After", AuthCookieService.CSRF_HEADER));

    configuration.setAllowCredentials(true);
    configuration.setMaxAge(3600L); // Cache preflight for 1 hour

    // Anybody can run a page at https://localhost, so cookies are never taken from there
    var app = new CorsConfiguration(configuration);
    app.setAllowedOriginPatterns(null);
    app.setAllowedOrigins(appOrigins);
    app.setAllowCredentials(false);

    return request -> appOrigins.contains(request.getHeader("Origin")) ? app : configuration;
  }

  @Bean
  public FilterRegistrationBean<JwtAuthenticationFilter> jwtFilterRegistration(
          JwtAuthenticationFilter filter) {
    var reg = new FilterRegistrationBean<>(filter);
    reg.setEnabled(false);   
    return reg;
  }

  @Bean
  public PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
  }
}
