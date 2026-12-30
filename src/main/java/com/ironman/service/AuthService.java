package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.RecentCounts;
import com.ironman.config.TooManyRequestsException;
import com.ironman.config.UnauthorizedException;
import com.ironman.dto.auth.AuthResponse;
import com.ironman.dto.auth.CodeSentResponse;
import com.ironman.dto.auth.ForgotPasswordRequest;
import com.ironman.dto.auth.LoginRequest;
import com.ironman.dto.auth.PhoneCodeRequest;
import com.ironman.dto.auth.RegisterRequest;
import com.ironman.dto.auth.ResetPasswordRequest;
import com.ironman.dto.auth.SignInPlace;
import com.ironman.dto.auth.VerifyEmailRequest;
import com.ironman.model.AuthCodePurpose;
import com.ironman.model.MessageKind;
import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.repository.UserRepository;
import java.time.Duration;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/** Signing up and in, and the codes that prove a phone number or an e-mail address. */
@Service
public class AuthService {
  private static final int WRONG_PASSWORDS = 10;
  private static final String WRONG_OWN_PASSWORD = "Your own password is wrong. Please type it again.";

  private final UserRepository userRepository;
  private final PasswordEncoder passwordEncoder;
  private final AuthCodeService authCodeService;
  private final SessionService sessionService;
  private final PrincipalService principalService;
  private final EmailService emailService;
  private final NotificationService notificationService;
  private final SmsService smsService;
  private final Brand brand;
  private final boolean showCodes;
  private final RecentCounts wrongPasswords = new RecentCounts(Duration.ofMinutes(15));
  /** So that the answer takes as long for a login that does not exist. */
  private final String nobodysPassword;

  public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, AuthCodeService authCodeService,
                     SessionService sessionService, PrincipalService principalService, EmailService emailService,
                     NotificationService notificationService, SmsService smsService, Brand brand,
                     @Value("${app.auth.show-codes}") boolean showCodes) {
    this.userRepository = userRepository;
    this.passwordEncoder = passwordEncoder;
    this.authCodeService = authCodeService;
    this.sessionService = sessionService;
    this.principalService = principalService;
    this.emailService = emailService;
    this.notificationService = notificationService;
    this.smsService = smsService;
    this.brand = brand;
    this.showCodes = showCodes;
    this.nobodysPassword = passwordEncoder.encode(UUID.randomUUID().toString());
  }

  public AuthResponse login(LoginRequest request, SignInPlace place) {
    User user = userRepository.findByLogin(request.login())
        .filter(found -> found.getPasswordHash() != null)
        .orElse(null);
    boolean right = user == null
        ? isRight(request.login().trim().toLowerCase(Locale.ROOT), request.password(), nobodysPassword)
        : isRight(user.getId().toString(), request.password(), user.getPasswordHash());
    if (!right) {
      throw new UnauthorizedException("Wrong phone number, e-mail address or password.");
    }
    if (!user.isActive()) {
      throw new UnauthorizedException("This account is switched off. Please call the shop.");
    }
    return sessionService.start(user, place);
  }

  /** For changes that need the password once more. On a phone that lies about it cannot be guessed either. */
  /** @param otherwise if nothing was typed: what it is needed for */
  void requirePassword(User user, String typed, String otherwise) {
    if (typed == null || !isRight(user.getId().toString(), typed, user.getPasswordHash())) {
      throw new BadRequestException(typed == null || typed.isBlank() ? otherwise : WRONG_OWN_PASSWORD);
    }
  }

  /** Counted for the account, wherever the tries come from. Somebody who is signed in stays signed in. */
  private boolean isRight(String account, String typed, String hash) {
    Duration wait = wrongPasswords.waitTime(account, WRONG_PASSWORDS);
    if (!wait.isZero()) {
      throw new TooManyRequestsException("Too many wrong passwords. Please wait "
          + Math.max(1, wait.toMinutes()) + " minutes, or choose a new password.", wait);
    }
    if (!passwordEncoder.matches(typed, hash)) {
      wrongPasswords.add(account);
      return false;
    }
    wrongPasswords.forget(account);
    return true;
  }

  // ── Phone number: signing up, or changing the own number ─────────────────

  /** The answer is the same whether the number has an account or not. */
  public CodeSentResponse sendPhoneCode(PhoneCodeRequest request) {
    String phone = PhoneNumbers.required(request.phone());
    requireSms();
    String code = authCodeService.issue(phone, AuthCodePurpose.phone_verification, null);
    sendSms(phone, code, request.language());
    return new CodeSentResponse("We have sent you a code by SMS.", showCodes ? code : null);
  }

  public AuthResponse register(RegisterRequest request, SignInPlace place) {
    String phone = PhoneNumbers.required(request.phone());
    String email = cleanEmail(request.email());
    return authCodeService.ifRight(phone, AuthCodePurpose.phone_verification, request.code(), () -> {
      // The office may have made an account without a password, for an order on the phone.
      User user = userRepository.findByPhone(phone).orElseGet(User::new);
      if (user.getPasswordHash() != null || user.getRole() != UserRole.customer || !user.isActive()) {
        throw new BadRequestException("This number already has an account. Please sign in, or choose a new password.");
      }
      requireFreeEmail(email, user);
      user.setFullName(request.fullName().trim());
      user.setPhone(phone);
      user.setPhoneVerified(true);
      user.setEmail(email);
      user.setEmailVerified(false);
      user.setPasswordHash(passwordEncoder.encode(request.password()));
      user.setLanguage("en".equals(request.language()) ? "en" : "bn");
      User saved = userRepository.save(user);
      notificationService.notifyUser(saved, MessageKind.account, null, null, "Welcome to " + brand.name(),
          "Your account is ready. You can book a pickup, and see at any time where your clothes are.");
      return sessionService.start(saved, place);
    });
  }

  // ── Email verification ───────────────────────────────────────────────────

  /** Sends a code to the own address. Only when somebody asks for it: signing up needs no e-mail address. */
  public CodeSentResponse sendVerificationCode() {
    User user = principalService.currentUser();
    if (user.getEmail() == null || user.isEmailVerified()) {
      return new CodeSentResponse("There is no e-mail address to confirm.", null);
    }
    String code = authCodeService.issue(user.getEmail(), AuthCodePurpose.email_verification, user.getId());
    emailService.sendOtpVerification(user.getEmail(), code, AuthCodeService.CODE_TTL_MINUTES, user.getLanguage());
    return new CodeSentResponse("We have sent you a code by e-mail.", showCodes ? code : null);
  }

  /** Confirms the own address and nothing else. */
  public void verifyEmail(VerifyEmailRequest request) {
    User me = principalService.currentUser();
    if (me.getEmail() == null || me.isEmailVerified()) {
      throw new BadRequestException("There is no e-mail address to confirm.");
    }
    authCodeService.ifRight(me.getEmail(), AuthCodePurpose.email_verification, request.code(), () -> {
      User user = userRepository.findById(me.getId()).orElseThrow();
      if (!me.getEmail().equals(user.getEmail())) {
        throw new BadRequestException("The e-mail address was changed in the meantime.");
      }
      user.setEmailVerified(true);
      return user;
    });
  }

  // ── Password reset ───────────────────────────────────────────────────────

  /** Sends a reset code. The answer never tells whether the account exists. */
  public CodeSentResponse requestPasswordReset(ForgotPasswordRequest request) {
    String login = cleanLogin(request.login());
    boolean byPhone = login.startsWith("+");
    if (byPhone) {
      requireSms();
    }
    String code = null;
    User user = userRepository.findByLogin(login)
        .filter(found -> found.isActive() && found.getPasswordHash() != null)
        .filter(found -> byPhone ? found.isPhoneVerified() : found.isEmailVerified())
        .orElse(null);
    if (user == null) {
      passwordEncoder.encode("nobody"); // takes as long as a code, so the time does not tell it either
    } else {
      try {
        code = authCodeService.issue(login, AuthCodePurpose.password_reset, user.getId());
        if (byPhone) {
          sendSms(login, code, user.getLanguage());
        } else {
          emailService.sendPasswordReset(login, code, AuthCodeService.CODE_TTL_MINUTES, user.getLanguage());
        }
      } catch (TooManyRequestsException tooMany) {
        // Said to nobody, because it would tell that the account exists. The code before is still valid.
      }
    }
    return new CodeSentResponse("If there is an account for this, we have sent a code. It is valid for "
        + AuthCodeService.CODE_TTL_MINUTES + " minutes.", showCodes ? code : null);
  }

  /** Ends all sign-ins of the account: whoever knew the old password is out. */
  public void resetPassword(ResetPasswordRequest request) {
    String login = cleanLogin(request.login());
    User changed = authCodeService.ifRight(login, AuthCodePurpose.password_reset, request.code(), () -> {
      User user = userRepository.findByLogin(login).filter(User::isActive)
          .orElseThrow(() -> new BadRequestException("This account cannot be used any more."));
      user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
      user.setPasswordFromOffice(false);
      sessionService.endAll(user.getId(), "password_changed");
      notificationService.passwordChanged(user);
      return user;
    });
    wrongPasswords.forget(changed.getId().toString());
  }

  // ── Helpers ──────────────────────────────────────────────────────────────

  static String cleanEmail(String email) {
    return email == null || email.isBlank() ? null : email.trim().toLowerCase(Locale.ROOT);
  }

  void requireFreePhone(String phone, User user) {
    if (phone != null && userRepository.findByPhone(phone)
        .filter(other -> !other.getId().equals(user.getId())).isPresent()) {
      throw new BadRequestException("This phone number already belongs to another account.");
    }
  }

  void requireFreeEmail(String email, User user) {
    if (email != null && userRepository.findByEmail(email)
        .filter(other -> !other.getId().equals(user.getId())).isPresent()) {
      throw new BadRequestException("This e-mail address already belongs to another account.");
    }
  }

  private static String cleanLogin(String login) {
    return login.indexOf('@') >= 0 ? cleanEmail(login) : PhoneNumbers.required(login);
  }

  private void requireSms() {
    if (!smsService.works() && !showCodes) {
      throw new BadRequestException("We cannot send an SMS yet. Please call the shop.");
    }
  }

  /** Short enough for one SMS. With Bangla letters that is 70 signs. */
  private void sendSms(String phone, String code, String language) {
    smsService.send(phone, brand.name(language) + ": " + ("en".equals(language)
        ? "your code is " + code + ". Never tell it to anybody."
        : "আপনার কোড " + code + "। কাউকে বলবেন না।"));
  }
}
