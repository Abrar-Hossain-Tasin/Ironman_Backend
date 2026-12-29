package com.ironman.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ironman.config.AppConfig;
import com.ironman.model.MessageKind;
import com.ironman.repository.UserSessionRepository;
import com.sun.net.httpserver.HttpServer;
import io.jsonwebtoken.Jwts;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Talks to a small server on this computer that answers like Google. */
class FirebasePushServiceTest {
  private static final UUID PERSON = UUID.randomUUID();
  private static final PushService.Message MESSAGE = new PushService.Message("Title", "Body", UUID.randomUUID(), MessageKind.news, null, null);

  @TempDir
  Path folder;
  private HttpServer google;
  private String url;
  private KeyPair keys;
  private final UserSessionRepository sessions = mock(UserSessionRepository.class);
  private final List<String> signIns = new ArrayList<>();
  private final List<String> messages = new ArrayList<>();

  @BeforeEach
  void start() throws Exception {
    keys = KeyPairGenerator.getInstance("RSA").generateKeyPair();
    google = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    url = "http://127.0.0.1:" + google.getAddress().getPort();
    google.createContext("/", exchange -> {
      String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      int status = 200;
      String answer = "{\"name\":\"projects/test/messages/1\"}";
      if (exchange.getRequestURI().getPath().equals("/token")) {
        signIns.add(body);
        answer = "{\"access_token\":\"short-" + signIns.size() + "\",\"expires_in\":3599}";
      } else {
        messages.add(exchange.getRequestURI().getPath() + " " + exchange.getRequestHeaders().getFirst("Authorization") + " " + body);
        if (body.contains("\"gone\"")) {
          status = 404;
          answer = "{\"error\":{\"status\":\"NOT_FOUND\",\"details\":[{\"errorCode\":\"UNREGISTERED\"}]}}";
        } else if (body.contains("\"busy\"")) {
          status = 503;
          answer = "{\"error\":{\"status\":\"UNAVAILABLE\",\"message\":\"busy\"}}";
        }
      }
      exchange.getResponseHeaders().add("Content-Type", "application/json");
      exchange.sendResponseHeaders(status, answer.length());
      exchange.getResponseBody().write(answer.getBytes(StandardCharsets.UTF_8));
      exchange.close();
    });
    google.start();
  }

  @AfterEach
  void stop() {
    google.stop(0);
  }

  @Test
  void aMessageGoesToEveryPhoneWithOneSignIn() throws Exception {
    phones("one", "two");
    var push = sender();
    UUID order = UUID.randomUUID();
    UUID atTheBell = UUID.randomUUID();
    UUID piece = UUID.randomUUID();
    push.send(PERSON, new PushService.Message("He is near", "Sohel comes in 15 minutes.", atTheBell, MessageKind.on_the_way, order, piece));
    push.send(PERSON, new PushService.Message("News", "Closed on Friday", null, MessageKind.news, null, null));
    assertThat(signIns).hasSize(1);
    assertThat(messages).hasSize(4).allMatch(message -> message.startsWith("/v1/projects/test-shop/messages:send Bearer short-1 "));
    assertThat(messages.get(0)).contains("\"token\":\"one\"", "\"title\":\"He is near\"", "\"channel_id\":\"messages\"");
    // With these the app opens the right page, also if it was closed
    assertThat(messages.get(0)).contains("\"id\":\"" + atTheBell + "\"", "\"kind\":\"on_the_way\"", "\"order\":\"" + order + "\"", "\"piece\":\"" + piece + "\"");
    assertThat(messages.get(2)).contains("\"kind\":\"news\"").doesNotContain("\"order\"", "\"piece\"", "\"id\"", "null");

    // Google can check who has signed it
    var form = URLDecoder.decode(signIns.get(0), StandardCharsets.UTF_8);
    var signed = Jwts.parser().verifyWith(keys.getPublic()).build().parseSignedClaims(form.substring(form.indexOf("assertion=") + 10)).getPayload();
    assertThat(signed.getIssuer()).isEqualTo("sender@test-shop.example");
    assertThat(signed.get("scope")).isEqualTo("https://www.googleapis.com/auth/firebase.messaging");
    assertThat(signed.getAudience()).containsExactly(url + "/token");
  }

  @Test
  void aPhoneWithoutTheAppIsForgotten() throws Exception {
    phones("gone", "two");
    sender().send(PERSON, MESSAGE);
    verify(sessions).forgetPushToken("gone");
    phones("gone");
    assertThatThrownBy(() -> sender().send(PERSON, MESSAGE)).isInstanceOf(PushService.NoPhoneException.class);
  }

  @Test
  void ifGoogleIsBusyItIsTriedAgainLaterButNeverTwiceOnOnePhone() throws Exception {
    phones("busy");
    assertThatThrownBy(() -> sender().send(PERSON, MESSAGE)).hasMessage("Firebase answered 503");
    verify(sessions, never()).forgetPushToken(any());
    phones("busy", "two");
    sender().send(PERSON, MESSAGE); // one of the two has it
  }

  @Test
  void aWrongKeyFileIsNoticedAtTheStart() {
    assertThatThrownBy(() -> sender(folder.resolve("missing.json"))).isInstanceOf(IllegalStateException.class).hasNoCause()
        .hasMessageContaining("PUSH_KEY_FILE");
  }

  private void phones(String... tokens) {
    when(sessions.findPushTokens(eq(PERSON), any())).thenReturn(List.of(tokens));
  }

  private FirebasePushService sender() throws Exception {
    String pem = "-----BEGIN PRIVATE KEY-----\n" + Base64.getMimeEncoder().encodeToString(keys.getPrivate().getEncoded()) + "\n-----END PRIVATE KEY-----\n";
    Path file = folder.resolve("key.json");
    Files.writeString(file, JsonMapper.shared().writeValueAsString(Map.of("project_id", "test-shop", "client_email", "sender@test-shop.example",
        "private_key", pem, "token_uri", url + "/token")));
    return sender(file);
  }

  private FirebasePushService sender(Path file) {
    return new FirebasePushService(new AppConfig().restTemplate(), sessions, new TransactionTemplate(mock(PlatformTransactionManager.class)),
        JsonMapper.shared(), file.toString(), url);
  }
}
