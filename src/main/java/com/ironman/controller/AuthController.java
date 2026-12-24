package com.ironman.controller;

import com.ironman.config.AuthCookieService;
import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.auth.AuthResponse;
import com.ironman.dto.auth.CodeSentResponse;
import com.ironman.dto.auth.CreateStaffRequest;
import com.ironman.dto.auth.CsrfResponse;
import com.ironman.dto.auth.ForgotPasswordRequest;
import com.ironman.dto.auth.LoginRequest;
import com.ironman.dto.auth.PhoneCodeRequest;
import com.ironman.dto.auth.RegisterRequest;
import com.ironman.dto.auth.ResetPasswordRequest;
import com.ironman.dto.auth.ResetStaffPasswordRequest;
import com.ironman.dto.auth.SignInPlace;
import com.ironman.dto.auth.UpdateStaffRequest;
import com.ironman.dto.auth.VerifyEmailRequest;
import com.ironman.dto.common.ApiMessage;
import com.ironman.dto.common.ReasonRequest;
import com.ironman.dto.user.AccountHistoryResponse;
import com.ironman.dto.user.UserSummary;
import com.ironman.service.AuthService;
import com.ironman.service.SessionService;
import com.ironman.service.StaffService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Needs(Right.OPEN)
public class AuthController {
  private final AuthService authService;
  private final SessionService sessionService;
  private final StaffService staffService;
  private final AuthCookieService authCookieService;

  /** Sends a code to a phone number, to sign up or to change the own number. */
  @PostMapping("/phone-code")
  public CodeSentResponse phoneCode(@Valid @RequestBody PhoneCodeRequest request) {
    return authService.sendPhoneCode(request);
  }

  @PostMapping("/register")
  public AuthResponse register(@Valid @RequestBody RegisterRequest request,
                               @RequestHeader(name = HttpHeaders.USER_AGENT, required = false) String userAgent,
                               HttpServletResponse response) {
    return writeAuthResponse(response, authService.register(request, SignInPlace.website(device(userAgent))));
  }

  @PostMapping("/login")
  public AuthResponse login(@Valid @RequestBody LoginRequest request,
                            @RequestHeader(name = HttpHeaders.USER_AGENT, required = false) String userAgent,
                            HttpServletResponse response) {
    return writeAuthResponse(response, authService.login(request, SignInPlace.website(device(userAgent))));
  }

  @PostMapping("/refresh")
  public AuthResponse refresh(@CookieValue(name = AuthCookieService.REFRESH_COOKIE, required = false) String refreshCookie,
                              HttpServletResponse response) {
    return writeAuthResponse(response, sessionService.renew(refreshCookie, null));
  }

  @GetMapping("/csrf")
  public CsrfResponse csrf(HttpServletResponse response) {
    String csrfToken = authCookieService.newCsrfToken();
    authCookieService.writeCsrfCookie(response, csrfToken);
    return new CsrfResponse(csrfToken);
  }

  /** Ends the sign-in itself, not only the cookies: a copy of them is worth nothing afterwards. */
  @PostMapping("/logout")
  public ApiMessage logout(@CookieValue(name = AuthCookieService.ACCESS_COOKIE, required = false) String accessCookie,
                           @CookieValue(name = AuthCookieService.REFRESH_COOKIE, required = false) String refreshCookie,
                           HttpServletResponse response) {
    sessionService.end(accessCookie, refreshCookie);
    authCookieService.clearAuthCookies(response);
    return new ApiMessage("Logged out.");
  }

  // ── Email verification ────────────────────────────────────────────────────

  @PostMapping("/send-verification")
  @Needs(Right.OWN_ACCOUNT)
  public CodeSentResponse sendVerification() {
    return authService.sendVerificationCode();
  }

  @PostMapping("/verify-email")
  @Needs(Right.OWN_ACCOUNT)
  public ApiMessage verifyEmail(@Valid @RequestBody VerifyEmailRequest request) {
    authService.verifyEmail(request);
    return new ApiMessage("Email address confirmed.");
  }

  // ── Password reset ────────────────────────────────────────────────────────

  @PostMapping("/forgot-password")
  public CodeSentResponse forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
    return authService.requestPasswordReset(request);
  }

  @PostMapping("/reset-password")
  public ApiMessage resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
    authService.resetPassword(request);
    return new ApiMessage("Password updated. You can now sign in with your new password.");
  }

  // ── Staff accounts ────────────────────────────────────────────────────────

  @PostMapping("/admin/create-staff")
  @Needs(Right.STAFF_ACCOUNTS)
  public UserSummary createStaff(@Valid @RequestBody CreateStaffRequest request) {
    return staffService.create(request);
  }

  @PutMapping("/admin/staff/{id}")
  @Needs(Right.STAFF_ACCOUNTS)
  public UserSummary updateStaff(@PathVariable UUID id,
                                 @Valid @RequestBody UpdateStaffRequest request) {
    return staffService.update(id, request);
  }

  @PutMapping("/admin/staff/{id}/activate")
  @Needs(Right.STAFF_ACCOUNTS)
  public UserSummary activateStaff(@PathVariable UUID id, @Valid @RequestBody ReasonRequest request) {
    return staffService.setActive(id, true, request);
  }

  /**
   * Soft-deactivates the staff account. Every sign-in ends at once, but the row + history
   * stay so payments/assignments retain a stable foreign key.
   */
  @PutMapping("/admin/staff/{id}/deactivate")
  @Needs(Right.STAFF_ACCOUNTS)
  public UserSummary deactivateStaff(@PathVariable UUID id, @Valid @RequestBody ReasonRequest request) {
    return staffService.setActive(id, false, request);
  }

  @GetMapping("/admin/staff/{id}/history")
  @Needs(Right.ACCOUNT_HISTORY)
  public AccountHistoryResponse staffHistory(@PathVariable UUID id) {
    return staffService.history(id);
  }

  @PutMapping("/admin/staff/{id}/reset-password")
  @Needs(Right.STAFF_ACCOUNTS)
  public ApiMessage resetStaffPassword(@PathVariable UUID id,
                                       @Valid @RequestBody ResetStaffPasswordRequest request) {
    staffService.resetPassword(id, request);
    return new ApiMessage("Staff password reset. Share the new password securely.");
  }

  private AuthResponse writeAuthResponse(HttpServletResponse response, AuthResponse auth) {
    String csrfToken = authCookieService.newCsrfToken();
    authCookieService.writeAuthCookies(response, auth, csrfToken);
    return auth.withCsrfToken(csrfToken);
  }

  /** For people, in the list of their sign-ins. For example "Chrome, Android". */
  static String device(String userAgent) {
    if (userAgent == null) {
      return null;
    }
    String browser = firstIn(userAgent, "Edg=Edge", "OPR=Opera", "SamsungBrowser=Samsung Internet", "Firefox=Firefox",
        "Chrome=Chrome", "Safari=Safari");
    String system = firstIn(userAgent, "Android=Android", "iPhone=iPhone", "iPad=iPad", "Windows=Windows",
        "Mac OS=Mac", "Linux=Linux");
    return browser == null || system == null ? null : browser + ", " + system;
  }

  private static String firstIn(String userAgent, String... names) {
    return Stream.of(names).map(name -> name.split("="))
        .filter(name -> userAgent.contains(name[0]))
        .map(name -> name[1])
        .findFirst().orElse(null);
  }
}
