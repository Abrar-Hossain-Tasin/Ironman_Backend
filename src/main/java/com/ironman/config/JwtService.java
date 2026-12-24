package com.ironman.config;

import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** The short token. It only says which sign-in it belongs to; everything else is asked from the database. */
@Service
public class JwtService {
  private final String jwtSecret;
  private final long accessTokenMinutes;

  public JwtService(
      @Value("${app.jwt.secret}") String jwtSecret,
      @Value("${app.jwt.access-token-minutes}") long accessTokenMinutes
  ) {
    this.jwtSecret = jwtSecret;
    this.accessTokenMinutes = accessTokenMinutes;
  }

  public long accessTokenMinutes() {
    return accessTokenMinutes;
  }

  public String generateAccessToken(UUID sessionId) {
    return Jwts.builder()
        .subject(sessionId.toString())
        .claim("token_use", "access")
        .issuedAt(Date.from(Instant.now()))
        .expiration(Date.from(Instant.now().plus(accessTokenMinutes, ChronoUnit.MINUTES)))
        .signWith(signingKey())
        .compact();
  }

  /** The sign-in of a token that we made and that is not too old. */
  public Optional<UUID> sessionId(String accessToken) {
    try {
      var claims = Jwts.parser().verifyWith(signingKey()).build().parseSignedClaims(accessToken).getPayload();
      return "access".equals(claims.get("token_use", String.class))
          ? Optional.of(UUID.fromString(claims.getSubject()))
          : Optional.empty();
    } catch (JwtException | IllegalArgumentException notOurs) {
      return Optional.empty();
    }
  }

  /** A text that only this backend can make from the given one, and always the same. */
  public String derive(String text) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(signingKey().getEncoded(), "HmacSHA256"));
      return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(text.getBytes(StandardCharsets.UTF_8)));
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException("HmacSHA256 is unavailable", ex);
    }
  }

  private SecretKey signingKey() {
    byte[] bytes = jwtSecret.getBytes(StandardCharsets.UTF_8);
    if (bytes.length < 32) {
      bytes = sha256(bytes);
    }
    return Keys.hmacShaKeyFor(bytes);
  }

  private byte[] sha256(byte[] bytes) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(bytes);
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 is unavailable", ex);
    }
  }
}
