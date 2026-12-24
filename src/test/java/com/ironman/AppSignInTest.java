package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.model.UserRole;
import com.ironman.support.Api;
import com.ironman.support.Person;
import com.ironman.support.Shop;
import java.net.http.HttpRequest.BodyPublishers;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The app signs in with tokens instead of cookies. */
class AppSignInTest extends ApiTest {
  private static final String APP = "https://localhost";
  private static final String WEBSITE = "http://localhost:3000";

  private String longToken;

  @Test
  void theAppGetsTokensAndNoCookies() {
    var customer = customer();
    var app = app(customer);
    assertThat(app.cookies()).isEmpty();
    assertThat(app.get("/users/me").ok().text("$.id")).isEqualTo(customer.id().toString());
    app.put("/users/me", "fullName", "Sadia Test", "phone", customer.phone(), "email", customer.email(), "language", "en").ok();
    var session = db.queryForMap("select client, device, app_version from user_sessions where user_id = ? and client = 'app'", customer.id());
    assertThat(session).containsEntry("device", "Ironman app, Android").containsEntry("app_version", "0.1.0");
    customer.api().get("/users/me").ok();
    visitor().asApp("0.1.0").post("/auth/app/login", "login", customer.phone(), "password", "wrong").refused(401);
  }

  @Test
  void aNewCustomerSignsUpInTheApp() {
    String phone = newPhone();
    var app = visitor().asApp("0.1.0");
    app.post("/auth/phone-code", "phone", phone).ok();
    var signedUp = app.post("/auth/app/register", "phone", phone, "code", outbox.smsCode(phone), "fullName", "Imran Test",
        "password", PASSWORD).ok();
    app.withToken(signedUp.text("$.accessToken")).get("/users/me").ok();
  }

  /** A delivery man without internet for hours is not signed out, because his last answer got lost. */
  @Test
  void theTokenBeforeStaysGoodUntilTheNewOneIsUsed() {
    var customer = customer();
    var app = app(customer);
    String first = longToken;
    String second = renew(app, first);
    db.update("update user_sessions set token_since = token_since - interval '5 hours' where user_id = ?", customer.id());
    assertThat(renew(app, first)).isEqualTo(second);
    String third = renew(app, second);
    app.post("/auth/app/refresh", "refreshToken", first).refused(401);
    db.update("update user_sessions set token_since = token_since - interval '25 hours' where user_id = ?", customer.id());
    app.post("/auth/app/refresh", "refreshToken", second).refused(401);
    renew(app, third);
    app.post("/auth/app/refresh", "refreshToken", null).refused(401);
  }

  @Test
  void signingOutInTheAppEndsTheSignIn() {
    var app = app(customer());
    app.post("/auth/app/logout", "refreshToken", longToken).ok();
    app.get("/users/me").refused(401);
    app.post("/auth/app/refresh", "refreshToken", longToken).refused(401);
  }

  @Test
  void theOfficeSeesWhenAPhoneWasLastHeardFrom() {
    var customer = customer();
    var app = app(customer);
    db.update("update user_sessions set last_used_at = now() - interval '2 hours' where user_id = ?", customer.id());
    app.get("/users/me").ok();
    assertThat(db.queryForObject("select last_used_at > now() - interval '1 minute' from user_sessions where user_id = ? and client = 'app'",
        Boolean.class, customer.id())).isTrue();
  }

  @Test
  void onePhoneGetsTheMessagesOfOnePerson() {
    var first = customer();
    var second = customer();
    app(first).post("/users/me/push-token", "token", "phone-of-the-family").ok();
    app(second).post("/users/me/push-token", "token", "phone-of-the-family").ok();
    assertThat(pushTokens(first.id())).isZero();
    assertThat(pushTokens(second.id())).isOne();
    first.api().post("/users/me/push-token", "token", "a-browser").refused(400);
  }

  @Test
  void anOldAppHasToBeUpdatedButWhatWasDoneIsTaken() {
    var man = staff(UserRole.delivery_man);
    var old = app(man).asApp("0.0.9");
    old.get("/delivery/stops").refused(426);
    visitor().asApp("0.0.9").post("/auth/app/login", "login", man.phone(), "password", PASSWORD).refused(426);
    // 404: the tap was looked at, there is only no such visit
    old.post("/delivery/stops/" + UUID.randomUUID() + "/on-my-way", "tap", Shop.tap(0)).refused(404);
    old.asApp("0.10.0").get("/delivery/stops").ok();
    old.asApp("nonsense<script>").get("/delivery/stops").ok();
  }

  @Test
  void cookiesAreNeverTakenFromThePagesOfTheApp() {
    var fromTheApp = visitor().send(visitor().request("/health").header("Origin", APP).GET());
    assertThat(fromTheApp.headers().firstValue("Access-Control-Allow-Origin")).contains(APP);
    assertThat(fromTheApp.headers().firstValue("Access-Control-Allow-Credentials")).isEmpty();
    var fromTheWebsite = visitor().send(visitor().request("/health").header("Origin", WEBSITE).GET());
    assertThat(fromTheWebsite.headers().firstValue("Access-Control-Allow-Credentials")).contains("true");

    // Another website may not send the header of the app, so it cannot get around the security token
    var asked = visitor().send(visitor().request("/users/me").header("Origin", "https://somebody-else.test")
        .header("Access-Control-Request-Method", "PUT").header("Access-Control-Request-Headers", "x-app-version")
        .method("OPTIONS", BodyPublishers.noBody()));
    asked.refused(403);
    var website = customer().api();
    website.send(website.request("/users/me").header("Content-Type", "application/json").header("X-App-Version", "0.1.0")
        .PUT(BodyPublishers.ofString("{\"fullName\":\"Somebody\"}"))).refused(403);
  }

  private Api app(Person person) {
    var app = visitor().asApp("0.1.0");
    var answer = app.post("/auth/app/login", "login", person.phone(), "password", PASSWORD).ok();
    longToken = answer.text("$.refreshToken");
    return app.withToken(answer.text("$.accessToken"));
  }

  private String renew(Api app, String token) {
    var answer = app.post("/auth/app/refresh", "refreshToken", token).ok();
    app.withToken(answer.text("$.accessToken"));
    return answer.text("$.refreshToken");
  }

  private int pushTokens(UUID person) {
    return db.queryForObject("select count(push_token) from user_sessions where user_id = ?", Integer.class, person);
  }
}
