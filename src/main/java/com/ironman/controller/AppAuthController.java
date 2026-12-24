package com.ironman.controller;

import com.ironman.config.AppVersion;
import com.ironman.config.JwtService;
import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.auth.AppSignInResponse;
import com.ironman.dto.auth.AuthResponse;
import com.ironman.dto.auth.LoginRequest;
import com.ironman.dto.auth.RegisterRequest;
import com.ironman.dto.auth.RenewRequest;
import com.ironman.dto.auth.SignInPlace;
import com.ironman.dto.common.ApiMessage;
import com.ironman.service.AuthService;
import com.ironman.service.SessionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Signing in with the app. The same sign-ins as on the website, but the app gets the tokens instead of cookies. */
@RestController
@RequestMapping("/api/v1/auth/app")
@RequiredArgsConstructor
@Needs(Right.OPEN)
public class AppAuthController {
  private final AuthService authService;
  private final SessionService sessionService;
  private final JwtService jwtService;

  @PostMapping("/login")
  public AppSignInResponse login(@Valid @RequestBody LoginRequest request,
                                 @RequestHeader(name = HttpHeaders.USER_AGENT, required = false) String userAgent,
                                 @RequestHeader(name = AppVersion.HEADER, required = false) String version) {
    return answer(authService.login(request, place(userAgent, version)));
  }

  @PostMapping("/register")
  public AppSignInResponse register(@Valid @RequestBody RegisterRequest request,
                                    @RequestHeader(name = HttpHeaders.USER_AGENT, required = false) String userAgent,
                                    @RequestHeader(name = AppVersion.HEADER, required = false) String version) {
    return answer(authService.register(request, place(userAgent, version)));
  }

  @PostMapping("/refresh")
  public AppSignInResponse refresh(@RequestBody RenewRequest request,
                                   @RequestHeader(name = AppVersion.HEADER, required = false) String version) {
    return answer(sessionService.renew(request.refreshToken(), AppVersion.clean(version)));
  }

  /** With the token in the header or the long one, because the short one may have run out. */
  @PostMapping("/logout")
  public ApiMessage logout(@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
                           @RequestBody(required = false) RenewRequest request) {
    String token = authorization != null && authorization.startsWith("Bearer ") ? authorization.substring(7) : null;
    sessionService.end(token, request == null ? null : request.refreshToken());
    return new ApiMessage("Logged out.");
  }

  private AppSignInResponse answer(AuthResponse auth) {
    return new AppSignInResponse(auth.accessToken(), auth.refreshToken(), jwtService.accessTokenMinutes(), auth.user());
  }

  private static SignInPlace place(String userAgent, String version) {
    return SignInPlace.app(userAgent != null && userAgent.contains("iPhone") ? "Ironman app, iPhone" : "Ironman app, Android",
        AppVersion.clean(version));
  }
}
