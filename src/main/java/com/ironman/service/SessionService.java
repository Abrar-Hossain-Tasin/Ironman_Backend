package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.JwtService;
import com.ironman.config.UnauthorizedException;
import com.ironman.dto.auth.AuthResponse;
import com.ironman.dto.auth.SignInPlace;
import com.ironman.dto.user.AccountHistoryResponse;
import com.ironman.dto.user.UserSummary;
import com.ironman.model.User;
import com.ironman.model.UserSession;
import com.ironman.repository.UserSessionRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The sign-ins. Each is a row in the database and is asked on every request, so ending one works at
 * once. The phone holds a short token for a few minutes and a long one that changes with every use.
 */
@Service
public class SessionService {
  /** The long token before stays valid this long, because on weak internet the answer can get lost. */
  static final Duration OLD_TOKEN_STAYS = Duration.ofMinutes(2);
  /**
   * In the app longer: a delivery man whose last answer got lost may have no internet for hours, and must not be signed out
   * with taps waiting on his phone. It ends at the latest when the phone uses the new token.
   */
  static final Duration OLD_TOKEN_STAYS_IN_THE_APP = Duration.ofDays(1);
  /** The office sees when a phone was last heard from, but not every request has to write that down. */
  private static final Duration HEARD_FROM = Duration.ofMinutes(1);
  private static final UUID NONE = new UUID(0, 0);

  private final UserSessionRepository sessions;
  private final JwtService jwtService;
  private final RightsService rightsService;
  private final Duration lifetime;
  private final SecureRandom random = new SecureRandom();

  public SessionService(UserSessionRepository sessions, JwtService jwtService, RightsService rightsService,
                        @Value("${app.jwt.refresh-token-days}") long refreshTokenDays) {
    this.sessions = sessions;
    this.jwtService = jwtService;
    this.rightsService = rightsService;
    this.lifetime = Duration.ofDays(refreshTokenDays);
  }

  @Transactional
  public AuthResponse start(User user, SignInPlace place) {
    byte[] bytes = new byte[32];
    random.nextBytes(bytes);
    String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    var session = new UserSession();
    session.setUser(user);
    session.setTokenHash(hash(token));
    session.setClient(place.client());
    session.setDevice(place.device());
    session.setAppVersion(place.appVersion());
    session.setExpiresAt(Instant.now().plus(lifetime));
    return tokens(sessions.save(session), token);
  }

  /** Whose request this is. Empty, if the sign-in has ended or the account is switched off. */
  @Transactional
  public Optional<UserSession> signedIn(String accessToken) {
    return jwtService.sessionId(accessToken).flatMap(this::stillSignedIn);
  }

  /** The same for a request that brings something else than the short token. */
  @Transactional
  public Optional<UserSession> stillSignedIn(UUID id) {
    return sessions.findWithUser(id)
        .filter(session -> session.isOpen() && session.getUser().isActive())
        .map(session -> {
          Instant now = Instant.now();
          if (session.isApp() && session.getLastUsedAt().isBefore(now.minus(HEARD_FROM))) {
            sessions.heardFrom(session.getId(), now);
          }
          return session;
        });
  }

  /**
   * Gives a new pair of tokens for the long one. The new long token is made from the old one, so a
   * phone that asks twice, or two pages at the same moment, get the same.
   */
  @Transactional
  public AuthResponse renew(String token, String appVersion) {
    if (token == null || token.isBlank()) {
      throw signInAgain();
    }
    String hash = hash(token);
    UserSession session = sessions.findByToken(hash)
        .filter(found -> found.isOpen() && found.getUser().isActive())
        .orElseThrow(SessionService::signInAgain);
    String next = jwtService.derive("next:" + token);
    Instant now = Instant.now();
    if (session.getTokenHash().equals(hash)) {
      session.setOldTokenHash(hash);
      session.setTokenHash(hash(next));
      session.setTokenSince(now);
    } else if (session.getTokenSince().plus(session.isApp() ? OLD_TOKEN_STAYS_IN_THE_APP : OLD_TOKEN_STAYS).isBefore(now)) {
      throw signInAgain();
    }
    session.setLastUsedAt(now);
    if (appVersion != null) {
      session.setAppVersion(appVersion);
    }
    session.setExpiresAt(now.plus(lifetime));
    return tokens(session, next);
  }

  /** Signing out with whatever the phone still has: the short token, the long one or none. */
  @Transactional
  public void end(String accessToken, String token) {
    Optional.ofNullable(accessToken).flatMap(jwtService::sessionId).flatMap(sessions::findById)
        .or(() -> Optional.ofNullable(token).map(SessionService::hash).flatMap(sessions::findByToken))
        .filter(session -> session.getEndedAt() == null)
        .ifPresent(session -> {
          session.setEndedAt(Instant.now());
          session.setEndReason("signed_out");
        });
  }

  /** A phone has one address, whoever is signed in on it. So nobody gets the messages of the person before. */
  @Transactional
  public void savePushToken(UUID id, String token) {
    UserSession session = sessions.findById(id).filter(UserSession::isApp)
        .orElseThrow(() -> new BadRequestException("Only the app gets messages."));
    String address = token == null || token.isBlank() ? null : token.trim();
    if (address != null) {
      sessions.forgetPushToken(address);
    }
    session.setPushToken(address);
  }

  @Transactional
  public void endAll(UUID user, String reason) {
    endOthers(user, NONE, reason);
  }

  @Transactional
  public int endOthers(UUID user, UUID thisOne, String reason) {
    return sessions.endAll(user, reason, thisOne, Instant.now());
  }

  @Transactional(readOnly = true)
  public List<UserSession> open(UUID user) {
    return sessions.findOpen(user, Instant.now());
  }

  /** Also those that have ended. */
  @Transactional(readOnly = true)
  public List<AccountHistoryResponse.SignIn> lastOnes(UUID user) {
    return sessions.findTop20ByUserIdOrderByLastUsedAtDesc(user).stream()
        .map(session -> new AccountHistoryResponse.SignIn(session.getDevice(), session.getStartedAt(), session.getLastUsedAt(),
            session.getEndedAt(), session.getEndReason()))
        .toList();
  }

  private AuthResponse tokens(UserSession session, String token) {
    return new AuthResponse(jwtService.generateAccessToken(session.getId()), token, "Cookie",
        UserSummary.ofMyself(rightsService.worker(session.getUser()), rightsService.of(session.getUser())), null);
  }

  private static UnauthorizedException signInAgain() {
    return new UnauthorizedException("Please sign in again.");
  }

  private static String hash(String token) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 is unavailable", ex);
    }
  }
}
