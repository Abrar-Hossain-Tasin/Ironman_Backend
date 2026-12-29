package com.ironman.service;

import com.ironman.repository.UserSessionRepository;
import io.jsonwebtoken.Jwts;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sends messages to the Android app with Firebase Cloud Messaging, which is free. It needs the key file of a service
 * account of the shop's own Firebase project. The path of the file is a setting, and the file is never in the project.
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "app.push.enabled", havingValue = "true")
public class FirebasePushService implements PushService {
  private static final String MAY_SEND = "https://www.googleapis.com/auth/firebase.messaging";
  private static final Duration AN_HOUR = Duration.ofHours(1);

  private final RestTemplate http;
  private final UserSessionRepository sessions;
  private final TransactionTemplate transaction;
  private final String messagesUrl;
  private final String tokenUrl;
  private final String account;
  private final PrivateKey key;
  private String accessToken;
  private Instant accessEnds = Instant.EPOCH;

  /** Reads the key at the start, so that a wrong file is noticed at once and not with the first message. */
  public FirebasePushService(RestTemplate http, UserSessionRepository sessions, TransactionTemplate transaction, JsonMapper json,
                             @Value("${app.push.key-file:}") String keyFile, @Value("${app.push.url}") String url) {
    this.http = http;
    this.sessions = sessions;
    this.transaction = transaction;
    try {
      JsonNode file = json.readTree(Files.readString(Path.of(keyFile)));
      messagesUrl = url + "/v1/projects/" + file.required("project_id").asString() + "/messages:send";
      tokenUrl = file.required("token_uri").asString();
      account = file.required("client_email").asString();
      key = read(file.required("private_key").asString());
    } catch (IOException | GeneralSecurityException | RuntimeException ex) {
      // The cause could show a part of the key
      throw new IllegalStateException("PUSH_ENABLED is true, but PUSH_KEY_FILE is not the key file of a Firebase service account");
    }
  }

  private static PrivateKey read(String pem) throws GeneralSecurityException {
    String base64 = pem.replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
    return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(base64)));
  }

  @Override
  public boolean works() {
    return true;
  }

  @Override
  public boolean reaches(UUID person) {
    return !sessions.findPushTokens(person, Instant.now()).isEmpty();
  }

  @Override
  public void send(UUID person, Message message) {
    boolean arrived = false;
    RuntimeException problem = null;
    for (String phone : sessions.findPushTokens(person, Instant.now())) {
      try {
        arrived |= sendTo(phone, message);
      } catch (RuntimeException ex) {
        problem = ex; // the other phones shall get it all the same
      }
    }
    if (arrived) {
      return; // a second try would ring twice on the phone that has it
    }
    if (problem != null) {
      throw problem;
    }
    throw new NoPhoneException();
  }

  /** @return false if the app is not on that phone any more */
  private boolean sendTo(String phone, Message message) {
    // Firebase takes only texts here
    var data = new HashMap<String, String>(Map.of("kind", message.kind().name()));
    if (message.id() != null) {
      data.put("id", message.id().toString());
    }
    if (message.order() != null) {
      data.put("order", message.order().toString());
    }
    if (message.piece() != null) {
      data.put("piece", message.piece().toString());
    }
    var body = Map.of("message", Map.of("token", phone, "notification", Map.of("title", message.title(), "body", message.body()), "data", data,
        "android", Map.of("priority", "HIGH", "notification", Map.of("channel_id", "messages"))));
    var headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    headers.setBearerAuth(accessToken());
    try {
      http.postForEntity(messagesUrl, new HttpEntity<>(body, headers), String.class);
      return true;
    } catch (HttpStatusCodeException refused) {
      String answer = refused.getResponseBodyAsString();
      if (answer.contains("UNREGISTERED") || answer.contains("SENDER_ID_MISMATCH")) {
        transaction.executeWithoutResult(work -> sessions.forgetPushToken(phone));
        return false;
      }
      if (refused.getStatusCode().value() == 401) {
        forgetAccess();
      }
      // The answer of Google repeats the address of the phone
      throw new IllegalStateException("Firebase answered " + refused.getStatusCode().value());
    }
  }

  private synchronized String accessToken() {
    Instant now = Instant.now();
    if (now.isBefore(accessEnds)) {
      return accessToken;
    }
    var signed = Jwts.builder().issuer(account).audience().single(tokenUrl).claim("scope", MAY_SEND)
        .issuedAt(Date.from(now)).expiration(Date.from(now.plus(AN_HOUR))).signWith(key, Jwts.SIG.RS256).compact();
    var form = new LinkedMultiValueMap<String, String>();
    form.put("grant_type", List.of("urn:ietf:params:oauth:grant-type:jwt-bearer"));
    form.put("assertion", List.of(signed));
    var headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
    var answer = http.postForObject(tokenUrl, new HttpEntity<>(form, headers), JsonNode.class);
    accessToken = answer.required("access_token").asString();
    accessEnds = now.plusSeconds(answer.path("expires_in").asLong(AN_HOUR.toSeconds()) - 120);
    return accessToken;
  }

  private synchronized void forgetAccess() {
    accessEnds = Instant.EPOCH;
  }
}
