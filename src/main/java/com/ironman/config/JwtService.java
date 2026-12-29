package com.ironman.config;

import io.jsonwebtoken.Claims;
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
  private static final String FOR_EVERYTHING = "access";
  private static final String FOR_THE_PLACE = "place";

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
        .claim("token_use", FOR_EVERYTHING)
        .issuedAt(Date.from(Instant.now()))
        .expiration(Date.from(Instant.now().plus(accessTokenMinutes, ChronoUnit.MINUTES)))
        .signWith(signingKey())
        .compact();
  }

  /** The sign-in of a token that we made and that is not too old. */
  public Optional<UUID> sessionId(String accessToken) {
    return claims(accessToken, FOR_EVERYTHING).map(claims -> UUID.fromString(claims.getSubject()));
  }

  /** The sign-in on this phone, and the visit that he is on the way to. Without a visit it is for the working hours of a day. */
  public record PlaceKey(UUID sessionId, UUID stopId) {}

  /**
   * The app of a delivery man goes on while his phone is in the pocket, and there it only has this. Whoever finds it can say
   * where he is, on the way to this one visit or until the evening, and nothing else.
   */
  public String generatePlaceKey(PlaceKey key, Instant until) {
    return Jwts.builder()
        .subject(key.sessionId().toString())
        .claim("token_use", FOR_THE_PLACE)
        .claim("stop", key.stopId() == null ? null : key.stopId().toString())
        .issuedAt(Date.from(Instant.now()))
        .expiration(Date.from(until))
        .signWith(signingKey())
        .compact();
  }

  public Optional<PlaceKey> placeKey(String key) {
    return claims(key, FOR_THE_PLACE)
        .map(claims -> new PlaceKey(UUID.fromString(claims.getSubject()),
            Optional.ofNullable(claims.get("stop", String.class)).map(UUID::fromString).orElse(null)));
  }

  private Optional<Claims> claims(String token, String use) {
    try {
      var claims = Jwts.parser().verifyWith(signingKey()).build().parseSignedClaims(token).getPayload();
      return use.equals(claims.get("token_use", String.class)) ? Optional.of(claims) : Optional.empty();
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
