package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.model.UserRole;
import java.net.http.HttpRequest.BodyPublishers;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class SignInTest extends ApiTest {
  private static final String ACCESS = "ironman_access_token";

  @Test
  void whoRegistersIsACustomerWhateverTheyAskFor() {
    var api = visitor();
    var answer = api.post("/auth/register", "fullName", "Nila", "email", "nila@test.local", "phone", "01711111111",
        "password", PASSWORD, "role", "admin").ok();
    assertThat(answer.text("$.user.role")).isEqualTo("customer");
    assertThat(api.get("/users/me").ok().text("$.email")).isEqualTo("nila@test.local");
    api.get("/admin/orders").refused(403);
    visitor().post("/auth/register", "fullName", "Nila", "email", "NILA@test.local", "phone", "01711111112",
        "password", PASSWORD).refused(400);
  }

  @Test
  void signingInNeedsTheRightPassword() {
    var customer = customer();
    var api = visitor();
    api.post("/auth/login", "email", customer.email(), "password", "Wrong-pass-1").refused(401);
    api.get("/users/me").refused(401);
    api.post("/auth/login", "email", customer.email().toUpperCase(), "password", PASSWORD).ok();
    assertThat(api.get("/users/me").ok().id()).isEqualTo(customer.id());
  }

  @Test
  void confirmingAnAddressNeverSignsAnybodyIn() {
    var admin = staff(UserRole.admin);
    var stranger = visitor();
    stranger.post("/auth/verify-email", "email", admin.email(), "code", "000000").refused(400);
    assertThat(stranger.cookies()).doesNotContainKey(ACCESS);

    var customer = customer();
    String code = outbox.code(customer.email(), "Verify your email");
    var answer = stranger.post("/auth/verify-email", "email", customer.email(), "code", code).ok();
    assertThat(stranger.cookies()).doesNotContainKey(ACCESS);
    assertThat(answer.text()).doesNotContainIgnoringCase("token").doesNotContain(customer.email());
    stranger.get("/users/me").refused(401);
    assertThat(customer.api().get("/users/me").ok().<Boolean>read("$.emailVerified")).isTrue();
    stranger.post("/auth/verify-email", "email", customer.email(), "code", code).refused(400);
    assertThat(stranger.cookies()).doesNotContainKey(ACCESS);
  }

  @Test
  void afterFiveWrongTriesEvenTheRightCodeIsRefused() {
    var customer = customer();
    String code = outbox.code(customer.email(), "Verify your email");
    String wrong = code.equals("111111") ? "222222" : "111111";
    // At the same moment and from different places, as somebody would who tries to guess it
    IntStream.range(0, 5).parallel().forEach(i ->
        visitor().post("/auth/verify-email", "email", customer.email(), "code", wrong).refused(400));
    customer.api().post("/auth/verify-email", "email", customer.email(), "code", code).refused(400);

    customer.api().post("/auth/send-verification", "email", customer.email()).ok();
    String newCode = outbox.code(customer.email(), "Verify your email");
    for (int tries = 0; newCode.equals(code) && tries < 100; tries++) {
      newCode = outbox.code(customer.email(), "Verify your email");
    }
    customer.api().post("/auth/verify-email", "email", customer.email(), "code", newCode).ok();
  }

  @Test
  void aForgottenPasswordIsChangedWithACodeThatWorksOnce() {
    var customer = customer();
    var api = visitor();
    api.post("/auth/forgot-password", "email", customer.email()).ok();
    String sameAnswer = api.post("/auth/forgot-password", "email", "nobody@test.local").ok().text();
    assertThat(sameAnswer).doesNotContainIgnoringCase("not found");
    String code = outbox.code(customer.email(), "Reset your password");
    api.post("/auth/reset-password", "email", customer.email(), "code", code, "newPassword", "New-pass-22").ok();
    api.post("/auth/reset-password", "email", customer.email(), "code", code, "newPassword", "New-pass-33").refused(400);
    visitor().post("/auth/login", "email", customer.email(), "password", PASSWORD).refused(401);
    visitor().post("/auth/login", "email", customer.email(), "password", "New-pass-22").ok();
  }

  @Test
  void aSignInIsRenewedAndEnded() {
    var api = customer().api();
    String first = api.cookies().get("ironman_refresh_token");
    api.post("/auth/refresh").ok();
    assertThat(api.cookies().get(ACCESS)).isNotBlank();
    assertThat(first).isNotBlank();
    api.get("/users/me").ok();
    api.post("/auth/logout").ok();
    assertThat(api.cookies()).doesNotContainKey(ACCESS);
    api.get("/users/me").refused(401);
    visitor().post("/auth/refresh").refused(400);
  }

  @Test
  void aChangeWithoutTheSecurityTokenIsRefused() {
    var api = customer().api();
    api.send(api.request("/users/me").header("Content-Type", "application/json")
        .PUT(BodyPublishers.ofString("{\"fullName\":\"x\",\"phone\":\"01700000000\"}"))).refused(403);
  }

  @Test
  void aPersonChangesTheirProfileAndPassword() {
    var customer = customer();
    var api = customer.api();
    assertThat(api.put("/users/me", "fullName", "New Name", "phone", "01912345678").ok().text("$.fullName")).isEqualTo("New Name");
    api.put("/users/me/password", "currentPassword", "Wrong-pass-1", "newPassword", "New-pass-22").refused(400);
    api.put("/users/me/password", "currentPassword", PASSWORD, "newPassword", "New-pass-22").ok();
    visitor().post("/auth/login", "email", customer.email(), "password", "New-pass-22").ok();
  }

  @Test
  void addressesBelongToOnePerson() {
    var customer = customer();
    var home = shop().address(customer);
    var office = customer.api().post("/users/me/addresses", "label", "Office", "addressLine1", "Floor 4", "area", "Test area",
        "city", "Dhaka", "defaultAddress", false).ok().id();
    customer.api().put("/users/me/addresses/" + office, "label", "Office", "addressLine1", "Floor 5", "area", "Test area",
        "city", "Dhaka", "defaultAddress", true).ok();
    assertThat(customer.api().get("/users/me/addresses").ok().<java.util.List<String>>read("$[?(@.defaultAddress==true)].addressLine1"))
        .containsExactly("Floor 5");
    var other = customer();
    other.api().delete("/users/me/addresses/" + home).refused(404);
    customer.api().delete("/users/me/addresses/" + home).ok();
    assertThat(customer.api().get("/users/me/addresses").ok().<Integer>read("$.length()")).isEqualTo(1);
  }
}
