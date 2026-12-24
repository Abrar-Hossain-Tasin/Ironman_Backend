package com.ironman.service;

import com.ironman.config.TooManyRequestsException;
import com.ironman.config.WrongCodeException;
import com.ironman.model.AuthCode;
import com.ironman.model.AuthCodePurpose;
import com.ironman.repository.AuthCodeRepository;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Issues and validates short-lived 6-digit codes that prove that a phone number or an e-mail address
 * belongs to somebody. Codes are stored hashed; only the plaintext form is ever sent.
 *
 * Replays are blocked by marking a code consumed; brute force is rate-limited
 * by capping attempts per row at {@link #MAX_ATTEMPTS}.
 */
@Service
public class AuthCodeService {

  public static final int CODE_TTL_MINUTES = 10;
  public static final int MAX_ATTEMPTS = 5;
  private static final int CODES_A_DAY = 5;
  private static final Duration BETWEEN_TWO = Duration.ofMinutes(1);
  private static final Duration DAY = Duration.ofDays(1);
  private static final SecureRandom RNG = new SecureRandom();

  private final AuthCodeRepository repository;
  private final PasswordEncoder passwordEncoder;
  private final int smsCodesADay;

  public AuthCodeService(AuthCodeRepository repository, PasswordEncoder passwordEncoder,
                         @Value("${app.sms.codes-a-day}") int smsCodesADay) {
    this.repository = repository;
    this.passwordEncoder = passwordEncoder;
    this.smsCodesADay = smsCodesADay;
  }

  /**
   * Generates a new code, invalidates any earlier outstanding ones for the same purpose, and returns
   * the plaintext code. Send it only after this has returned: no SMS inside a transaction.
   *
   * @param sentTo a phone number as {@link PhoneNumbers} spells it, or an e-mail address in small letters
   * @param user   empty, if there is no account yet
   */
  @Transactional
  public String issue(String sentTo, AuthCodePurpose purpose, UUID user) {
    repository.oneAfterTheOther();
    Instant now = Instant.now();
    checkLimits(sentTo, purpose, now);
    repository.findBySentToAndPurposeAndConsumedAtIsNull(sentTo, purpose)
        .forEach(existing -> existing.setConsumedAt(now));

    String code = randomSixDigitCode();
    AuthCode entity = new AuthCode();
    entity.setSentTo(sentTo);
    entity.setUserId(user);
    entity.setPurpose(purpose);
    entity.setCodeHash(passwordEncoder.encode(code));
    entity.setCreatedAt(now);
    entity.setExpiresAt(now.plus(Duration.ofMinutes(CODE_TTL_MINUTES)));
    repository.save(entity);
    return code;
  }

  private void checkLimits(String sentTo, AuthCodePurpose purpose, Instant now) {
    var ofToday = repository.findBySentToAndCreatedAtAfterOrderByCreatedAtDesc(sentTo, now.minus(DAY));
    // Somebody who hears at the sign-up that the number has an account asks for a new password right away.
    ofToday.stream().filter(code -> code.getPurpose() == purpose).findFirst().ifPresent(last -> {
      Duration wait = BETWEEN_TWO.minus(Duration.between(last.getCreatedAt(), now));
      if (wait.toMillis() > 0) {
        throw new TooManyRequestsException("A code was sent a moment ago. You can ask for another one after a minute.", wait);
      }
    });
    boolean shopLimit = sentTo.startsWith("+")
        && repository.countBySentToStartingWithAndCreatedAtAfter("+", now.minus(DAY)) >= smsCodesADay;
    if (ofToday.size() >= CODES_A_DAY || shopLimit) {
      throw new TooManyRequestsException("No more codes today. Please call the shop, or try again tomorrow.", DAY);
    }
  }

  /**
   * Does something, if the code is right. The code is used up together with it, so if it does not
   * work out, the same code can be typed again.
   *
   * <p>Wrong tries are saved even though it refuses. Otherwise the count would be undone together
   * with the error, and a code could be guessed.
   */
  @Transactional(propagation = Propagation.REQUIRES_NEW, noRollbackFor = WrongCodeException.class)
  public <T> T ifRight(String sentTo, AuthCodePurpose purpose, String submittedCode, Supplier<T> work) {
    AuthCode entity = repository
        .findTopBySentToAndPurposeAndConsumedAtIsNullOrderByCreatedAtDesc(sentTo, purpose)
        .filter(found -> found.getExpiresAt().isAfter(Instant.now()) && found.getAttempts() < MAX_ATTEMPTS)
        .orElseThrow(WrongCodeException::new);
    if (!passwordEncoder.matches(PhoneNumbers.plainDigits(submittedCode), entity.getCodeHash())) {
      entity.setAttempts(entity.getAttempts() + 1);
      throw new WrongCodeException();
    }
    entity.setConsumedAt(Instant.now());
    return work.get();
  }

  private static String randomSixDigitCode() {
    return String.format("%06d", RNG.nextInt(1_000_000));
  }
}
