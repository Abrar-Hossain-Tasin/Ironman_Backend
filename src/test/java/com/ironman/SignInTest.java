package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ironman.config.TooManyRequestsException;
import com.ironman.model.AuthCodePurpose;
import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.repository.AuthCodeRepository;
import com.ironman.service.AuthCodeService;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class SignInTest extends ApiTest {
  private static final String ACCESS = "ironman_access_token";
  private static final String REFRESH = "ironman_refresh_token";

  @Autowired
  private AuthCodeRepository codes;

  // ── Signing up ───────────────────────────────────────────────────────────

  @Test
  void whoSignsUpIsACustomerWhateverTheyAskFor() {
    var api = visitor();
    String phone = newPhone();
    var answer = api.post("/auth/register", "fullName", "Nila", "phone", phone, "code", phoneCode(phone),
        "password", PASSWORD, "role", "owner").ok();
    assertThat(answer.text("$.user.role")).isEqualTo("customer");
    assertThat(answer.<Boolean>read("$.user.phoneVerified")).isTrue();
    assertThat(answer.<List<String>>read("$.user.rights")).contains("BOOK").doesNotContain("STAFF_ACCOUNTS", "DELIVER");
    assertThat(api.get("/users/me").ok().text("$.email")).isNull();
    api.get("/admin/stops").refused(403);
  }

  @Test
  void signingUpNeedsTheCodeFromTheSms() {
    String phone = newPhone();
    var api = visitor();
    api.post("/auth/phone-code", "phone", "0" + phone.substring(4, 8) + " " + phone.substring(8)).ok();
    String code = outbox.smsCode(phone);
    api.post("/auth/register", "fullName", "Nila", "phone", phone, "code", other(code), "password", PASSWORD).refused(400);
    api.post("/auth/register", "fullName", "Nila", "phone", phone, "password", PASSWORD).refused(400);
    assertThat(users.findByPhone(phone)).isEmpty();
    // Something else was wrong, so the same code may be typed again. In Bangla digits and with a space, too.
    api.post("/auth/register", "fullName", "Nila", "phone", phone, "code", code, "password", "short").refused(400);
    String bangla = code.chars().mapToObj(digit -> String.valueOf((char) (digit - '0' + '০'))).reduce("", String::concat);
    api.post("/auth/register", "fullName", "Nila", "phone", phone, "code", bangla.substring(0, 3) + " " + bangla.substring(3),
        "password", PASSWORD).ok();
    visitor().post("/auth/register", "fullName", "Nila", "phone", phone, "code", code, "password", PASSWORD).refused(400);
  }

  @Test
  void aNumberWithAnAccountIsNotTakenOver() {
    var customer = customer();
    aMinuteLater(customer.phone());
    var answer = visitor().post("/auth/phone-code", "phone", customer.phone()).ok();
    assertThat(answer.text()).isEqualTo(visitor().post("/auth/phone-code", "phone", newPhone()).ok().text());
    visitor().post("/auth/register", "fullName", "Somebody", "phone", customer.phone(), "code", outbox.smsCode(customer.phone()),
        "password", "Another-pass-1").refused(400);
    signedIn(customer.phone(), PASSWORD);
    String phone = newPhone();
    visitor().post("/auth/register", "fullName", "Somebody", "phone", phone, "code", phoneCode(phone), "password", PASSWORD,
        "email", customer.email().toUpperCase()).refused(400);
  }

  @Test
  void whoOrderedOnThePhoneGetsTheirAccountBySigningUp() {
    var known = new User();
    known.setFullName("Known from the phone");
    known.setPhone(newPhone());
    known = users.save(known);
    var api = visitor();
    api.post("/auth/register", "fullName", "Nila", "phone", known.getPhone(), "code", phoneCode(known.getPhone()),
        "password", PASSWORD).ok();
    assertThat(api.get("/users/me").ok().id()).isEqualTo(known.getId());
  }

  // ── Signing in ───────────────────────────────────────────────────────────

  @Test
  void signingInWorksWithThePhoneNumberOrTheAddress() {
    var customer = customer();
    var api = visitor();
    api.post("/auth/login", "login", customer.phone(), "password", "Wrong-pass-1").refused(401);
    api.get("/users/me").refused(401);
    String digits = customer.phone().substring(4);
    for (String login : List.of(customer.phone(), "0" + digits, "880" + digits, "0" + digits.substring(0, 4) + "-" + digits.substring(4),
        customer.email(), " " + customer.email().toUpperCase())) {
      assertThat(signedIn(login, PASSWORD).get("/users/me").ok().id()).isEqualTo(customer.id());
    }
    String unknown = visitor().post("/auth/login", "login", "nobody@test.local", "password", PASSWORD).refused(401).text("$.detail");
    assertThat(visitor().post("/auth/login", "login", customer.email(), "password", "Wrong-pass-1").text("$.detail")).isEqualTo(unknown);
  }

  @Test
  void afterTenWrongPasswordsTheAccountWaits() {
    var customer = customer();
    IntStream.range(0, 10).parallel().forEach(i -> // from ten different places
        visitor().post("/auth/login", "login", customer.email(), "password", "Wrong-pass-" + i).refused(401));
    var refused = visitor().post("/auth/login", "login", customer.phone(), "password", PASSWORD).refused(429);
    assertThat(refused.headers().firstValueAsLong("Retry-After").orElse(0)).isBetween(600L, 900L);
    customer.api().get("/users/me").ok(); // who is signed in stays signed in
    signedIn(customer().phone(), PASSWORD);

    String code = resetCode(customer.phone());
    visitor().post("/auth/reset-password", "login", customer.phone(), "code", code, "newPassword", "New-pass-22").ok();
    signedIn(customer.phone(), "New-pass-22");
  }

  @Test
  void onAPhoneThatIsSignedInThePasswordCannotBeGuessedEither() {
    var customer = customer();
    for (int i = 0; i < 5; i++) {
      customer.api().put("/users/me/password", "currentPassword", "guess-" + i, "newPassword", "New-pass-22").refused(400);
      customer.api().put("/users/me", "fullName", "x", "phone", newPhone(), "phoneCode", "123456", "currentPassword", "guess-" + i)
          .refused(400);
    }
    customer.api().put("/users/me/password", "currentPassword", PASSWORD, "newPassword", "New-pass-22").refused(429);
    customer.api().get("/users/me").ok();
  }

  /** The entries before the last one were written by whoever sends the request. */
  @Test
  void anInventedPlaceDoesNotHelp() {
    var stranger = visitor();
    for (int i = 0; i <= 20; i++) {
      var request = stranger.request("/tracking/IRM-" + i + "?phone=1234").GET().setHeader("X-Forwarded-For", "9.9.9." + i + ", 198.51.100.7");
      stranger.send(request).refused(i < 20 ? 404 : 429);
    }
  }

  @Test
  void anAddressInAnotherSpellingIsCheckedTheSameWay() {
    var stranger = visitor();
    for (int i = 0; i < 10; i++) {
      stranger.post("/auth/%6Cogin", "login", newPhone(), "password", PASSWORD).refused(401); // %6C is an l
    }
    stranger.post("/auth/%6Cogin", "login", newPhone(), "password", PASSWORD).refused(429);

    var api = customer().api();
    var plain = api.request("/users/me/sessions").DELETE().build(); // without the security token
    var other = URI.create(plain.uri().toString().replace("/api/", "/%61pi/"));
    api.send(HttpRequest.newBuilder(plain, (name, value) -> true).uri(other)).refused(403);
  }

  @Test
  void aSwitchedOffAccountStopsAtOnce() {
    var ironer = staff(UserRole.ironer);
    ironer.api().get("/notifications").ok();
    var operations = shop().operations().api();
    operations.put("/auth/admin/staff/" + ironer.id() + "/deactivate", "reason", "Left the shop").ok();
    ironer.api().get("/notifications").refused(401);
    ironer.api().post("/auth/refresh").refused(401);
    visitor().post("/auth/login", "login", ironer.phone(), "password", PASSWORD).refused(401);
    operations.put("/auth/admin/staff/" + ironer.id() + "/activate", "reason", "Is back").ok();
    ironer.api().get("/notifications").refused(401); // signs in again
    var back = signedIn(ironer.phone(), PASSWORD);
    back.get("/notifications").ok();
    // A sign-in that began just before the switching off is not among those that were ended.
    assertThat(db.update("update users set is_active = false where id = ?::uuid", ironer.id().toString())).isEqualTo(1);
    back.get("/notifications").refused(401);
    back.post("/auth/refresh").refused(401);
  }

  @Test
  void aNewRoleCountsAtOnce() {
    var person = staff(UserRole.ironer);
    person.api().post("/delivery/location", "latitude", 23.7, "longitude", 90.4).refused(403);
    shop().operations().api().put("/auth/admin/staff/" + person.id(), "fullName", person.name(), "phone", person.phone(),
        "role", "delivery_man", "active", true, "reason", "Changes to delivery").ok();
    person.api().post("/delivery/location", "latitude", 23.7, "longitude", 90.4).ok();
  }

  // ── A sign-in and its end ────────────────────────────────────────────────

  @Test
  void aSignInIsRenewedWithANewTokenEveryTime() {
    var customer = customer();
    var api = customer.api();
    var lostAnswer = api.copy();
    String first = api.cookies().get(REFRESH);
    api.post("/auth/refresh").ok();
    String second = api.cookies().get(REFRESH);
    assertThat(second).isNotBlank().isNotEqualTo(first);
    api.get("/users/me").ok();

    // The answer got lost on weak internet, so the phone asks again with the token before.
    lostAnswer.post("/auth/refresh").ok();
    assertThat(lostAnswer.cookies().get(REFRESH)).isEqualTo(second);
    api.post("/auth/refresh").ok();

    var stolen = api.copy();
    api.post("/auth/refresh").ok();
    db.update("update user_sessions set token_since = token_since - interval '3 minutes' where user_id = ?", customer.id());
    stolen.post("/auth/refresh").refused(401);
    api.post("/auth/refresh").ok();
    visitor().post("/auth/refresh").refused(401);
  }

  @Test
  void signingOutEndsTheSignInAndNotOnlyTheCookies() {
    var api = customer().api();
    var copy = api.copy();
    copy.get("/users/me").ok();
    api.post("/auth/logout").ok();
    assertThat(api.cookies()).doesNotContainKeys(ACCESS, REFRESH);
    api.get("/users/me").refused(401);
    copy.get("/users/me").refused(401);
    copy.post("/auth/refresh").refused(401);
    visitor().post("/auth/logout").ok();
  }

  @Test
  void aLostPhoneIsSignedOutFromAnotherOne() {
    var customer = customer();
    var lost = customer.api();
    var here = signedIn(customer.phone(), PASSWORD);
    var all = here.get("/users/me/sessions").ok();
    assertThat(all.<List<Boolean>>read("$[*].thisOne")).containsExactlyInAnyOrder(true, false);
    here.delete("/users/me/sessions").ok();
    lost.get("/users/me").refused(401);
    lost.post("/auth/refresh").refused(401);
    assertThat(here.get("/users/me/sessions").ok().<List<Boolean>>read("$[*].thisOne")).containsExactly(true);
  }

  @Test
  void aChangeWithoutTheSecurityTokenIsRefused() {
    var api = customer().api();
    api.send(api.request("/users/me").header("Content-Type", "application/json")
        .PUT(BodyPublishers.ofString("{\"fullName\":\"x\",\"phone\":\"01700000000\"}"))).refused(403);
  }

  // ── Codes ────────────────────────────────────────────────────────────────

  @Test
  void codesAreLimitedBecauseEverySmsCostsMoney() {
    String phone = newPhone();
    phoneCode(phone);
    var refused = visitor().post("/auth/phone-code", "phone", phone).refused(429);
    assertThat(refused.headers().firstValueAsLong("Retry-After").orElse(0)).isBetween(1L, 60L);
    for (int i = 0; i < 4; i++) {
      aMinuteLater(phone);
      phoneCode(phone);
    }
    aMinuteLater(phone);
    visitor().post("/auth/phone-code", "phone", phone).refused(429);
    assertThat(outbox.smsTo(phone)).hasSize(5);
    visitor().post("/auth/phone-code", "phone", "02 9871234").refused(400);

    var smallShop = new AuthCodeService(codes, passwords, 5);
    assertThatThrownBy(() -> smallShop.issue(newPhone(), AuthCodePurpose.phone_verification, null))
        .isInstanceOf(TooManyRequestsException.class);
    assertThat(smallShop.issue("costs.nothing@test.local", AuthCodePurpose.email_verification, null)).hasSize(6);
  }

  @Test
  void twoAtTheSameMomentBringOneCode() {
    String phone = newPhone();
    IntStream.range(0, 6).parallel().forEach(i -> visitor().post("/auth/phone-code", "phone", phone));
    assertThat(outbox.smsTo(phone)).hasSize(1);
  }

  @Test
  void anAddressIsConfirmedOnlyByItsOwner() {
    var owner = staff(UserRole.owner);
    var stranger = visitor();
    stranger.post("/auth/verify-email", "login", owner.email(), "code", "000000").refused(401);
    assertThat(stranger.cookies()).doesNotContainKey(ACCESS);

    var customer = customer();
    customer.api().post("/auth/verify-email", "code", "000000").refused(400); // nobody has asked for a code yet
    customer.api().post("/auth/send-verification").ok();
    String code = outbox.code(customer.email(), "Confirm your e-mail address");
    customer().api().post("/auth/verify-email", "code", code).refused(400);
    assertThat(customer.api().get("/users/me").ok().<Boolean>read("$.emailVerified")).isFalse();
    var answer = customer.api().post("/auth/verify-email", "code", code).ok();
    assertThat(answer.text()).doesNotContainIgnoringCase("token").doesNotContain(customer.email());
    assertThat(customer.api().get("/users/me").ok().<Boolean>read("$.emailVerified")).isTrue();
    customer.api().post("/auth/verify-email", "code", code).refused(400);
  }

  @Test
  void afterFiveWrongTriesEvenTheRightCodeIsRefused() {
    String phone = newPhone();
    String code = phoneCode(phone);
    // At the same moment and from different places, as somebody would who tries to guess it
    IntStream.range(0, 5).parallel().forEach(i -> visitor().post("/auth/register", "fullName", "Nila", "phone", phone,
        "code", other(code), "password", PASSWORD).refused(400));
    visitor().post("/auth/register", "fullName", "Nila", "phone", phone, "code", code, "password", PASSWORD).refused(400);
    aMinuteLater(phone);
    visitor().post("/auth/register", "fullName", "Nila", "phone", phone, "code", phoneCode(phone), "password", PASSWORD).ok();
  }

  @Test
  void aForgottenPasswordIsChangedWithACodeThatWorksOnce() {
    var customer = customer(); // the code for the sign-up came a moment ago, and that is no reason to wait
    String answer = visitor().post("/auth/forgot-password", "login", customer.phone()).ok().text();
    assertThat(visitor().post("/auth/forgot-password", "login", newPhone()).ok().text()).isEqualTo(answer);
    String code = outbox.smsCode(customer.phone());
    assertThat(answer).doesNotContain(code);
    visitor().post("/auth/reset-password", "login", customer.phone(), "code", code, "newPassword", "New-pass-22").ok();
    visitor().post("/auth/reset-password", "login", customer.phone(), "code", code, "newPassword", "New-pass-33").refused(400);
    visitor().post("/auth/login", "login", customer.phone(), "password", PASSWORD).refused(401);
    signedIn(customer.phone(), "New-pass-22");
    customer.api().get("/users/me").refused(401); // whoever knew the old password is out
  }

  @Test
  void anAddressThatIsNotConfirmedGetsNoCode() {
    var customer = customer();
    visitor().post("/auth/forgot-password", "login", customer.email()).ok();
    customer.api().post("/auth/send-verification").ok();
    customer.api().post("/auth/verify-email", "code", outbox.code(customer.email(), "Confirm your e-mail address")).ok();
    assertThat(outbox.to(customer.email())).noneMatch(mail -> mail.subject().contains("Your new password"));
    aMinuteLater(customer.email());
    visitor().post("/auth/forgot-password", "login", customer.email()).ok();
    String code = outbox.code(customer.email(), "Your new password");
    visitor().post("/auth/reset-password", "login", customer.email(), "code", code, "newPassword", "New-pass-22").ok();
    signedIn(customer.email(), "New-pass-22");
  }

  // ── The own account ──────────────────────────────────────────────────────

  @Test
  void aNewPasswordSignsOutAllOtherPhones() {
    var customer = customer();
    var other = signedIn(customer.phone(), PASSWORD);
    var api = customer.api();
    api.put("/users/me/password", "currentPassword", "Wrong-pass-1", "newPassword", "New-pass-22").refused(400);
    api.put("/users/me/password", "currentPassword", PASSWORD, "newPassword", "বাংলা অক্ষরের খুব লম্বা একটা পাসওয়ার্ড").refused(400);
    api.put("/users/me/password", "currentPassword", PASSWORD, "newPassword", "New-pass-22").ok();
    api.get("/users/me").ok();
    other.get("/users/me").refused(401);
    signedIn(customer.phone(), "New-pass-22");
  }

  @Test
  void aNewPhoneNumberNeedsThePasswordAndItsCode() {
    var customer = customer();
    var api = customer.api();
    assertThat(api.put("/users/me", "fullName", "New Name", "phone", customer.phone(), "email", customer.email(), "language", "en")
        .ok().text("$.fullName")).isEqualTo("New Name");
    String next = newPhone();
    String code = phoneCode(next);
    api.put("/users/me", "fullName", "New Name", "phone", next, "email", customer.email(), "phoneCode", code).refused(400);
    api.put("/users/me", "fullName", "New Name", "phone", next, "email", customer.email(), "phoneCode", other(code),
        "currentPassword", PASSWORD).refused(400);
    var changed = api.put("/users/me", "fullName", "New Name", "phone", next, "email", customer.email(), "phoneCode", code,
        "currentPassword", PASSWORD).ok();
    assertThat(changed.text("$.phone")).isEqualTo(next);
    assertThat(changed.text("$.language")).isEqualTo("en");
    signedIn(next, PASSWORD);
    visitor().post("/auth/login", "login", customer.phone(), "password", PASSWORD).refused(401);

    String taken = customer().phone();
    aMinuteLater(taken);
    api.put("/users/me", "fullName", "New Name", "phone", taken, "email", customer.email(), "phoneCode", phoneCode(taken),
        "currentPassword", PASSWORD).refused(400);
  }

  @Test
  void aNewAddressNeedsThePasswordAndIsConfirmedAgain() {
    var customer = customer();
    var api = customer.api();
    String next = "new." + customer.email();
    api.put("/users/me", "fullName", customer.name(), "phone", customer.phone(), "email", next).refused(400);
    var changed = api.put("/users/me", "fullName", customer.name(), "phone", customer.phone(), "email", next,
        "currentPassword", PASSWORD).ok();
    assertThat(changed.<Boolean>read("$.emailVerified")).isFalse();
    api.post("/auth/send-verification").ok();
    api.post("/auth/verify-email", "code", outbox.code(next, "Confirm your e-mail address")).ok();
    api.put("/users/me", "fullName", customer.name(), "phone", customer.phone(), "email", "", "currentPassword", PASSWORD).ok();
    assertThat(api.get("/users/me").ok().text("$.email")).isNull();
  }

  @Test
  void addressesBelongToOnePerson() {
    var customer = customer();
    var home = shop().address(customer);
    var office = customer.api().post("/users/me/addresses", "label", "Office", "addressLine1", "Floor 4", "areaId", shop().area(),
        "city", "Dhaka", "defaultAddress", false).ok().id();
    customer.api().put("/users/me/addresses/" + office, "label", "Office", "addressLine1", "Floor 5", "areaId", shop().area(),
        "city", "Dhaka", "defaultAddress", true).ok();
    assertThat(customer.api().get("/users/me/addresses").ok().<List<String>>read("$[?(@.defaultAddress==true)].addressLine1"))
        .containsExactly("Floor 5");
    var other = customer();
    other.api().delete("/users/me/addresses/" + home).refused(404);
    customer.api().delete("/users/me/addresses/" + home).ok();
    assertThat(customer.api().get("/users/me/addresses").ok().<Integer>read("$.length()")).isEqualTo(1);
  }

  private String resetCode(String phone) {
    aMinuteLater(phone);
    visitor().post("/auth/forgot-password", "login", phone).ok();
    return outbox.smsCode(phone);
  }

  private static String other(String code) {
    return code.equals("111111") ? "222222" : "111111";
  }
}
