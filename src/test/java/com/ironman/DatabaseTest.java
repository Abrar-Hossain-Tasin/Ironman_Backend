package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessException;

/** The tables come only from the files, and the backend's login may do only its work. */
class DatabaseTest extends ApiTest {

  @Test
  void theBackendUsesItsOwnLogin() {
    assertThat(db.queryForObject("select current_user", String.class)).isEqualTo("ironman_backend");
    assertThat(db.queryForObject("select rolsuper from pg_roles where rolname = current_user", Boolean.class)).isFalse();
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "delete from orders", "delete from payments", "delete from order_tracking", "delete from users",
      "truncate payments cascade", "drop table payments", "alter table payments disable trigger all",
      "alter table payments drop constraint payments_pkey cascade", "create table app.extra (id int)",
      "select * from flyway_schema_history", "set role ironman_owner"})
  void aMistakeInTheBackendCannotDestroyHistory(String mistake) {
    assertThatThrownBy(() -> db.execute(mistake)).isInstanceOf(DataAccessException.class);
  }

  @Test
  void aRefusedRowIsNotShown() {
    var person = customer();
    assertThatThrownBy(() -> db.update("""
        insert into users (full_name, email, phone, password_hash) values ('Second', ?, '01999999999', ?)""",
        person.email(), "secret-hash"))
        .hasMessageContaining("users_email")
        .satisfies(refused -> assertThat(everything(refused)).doesNotContain(person.email(), "secret-hash"));
  }

  @Test
  void whoIsSecondAtTheSameMomentGetsAnAnswerAndNoServerError() {
    var states = IntStream.range(0, 8).parallel().mapToObj(i -> visitor().post("/auth/register", "fullName", "Same person",
        "email", "same@test.local", "phone", "01655555555", "password", PASSWORD).status()).toList();
    assertThat(states).allMatch(state -> List.of(200, 400, 409).contains(state));
    assertThat(states).containsOnlyOnce(200);
  }

  private static String everything(Throwable refused) {
    var text = new StringBuilder();
    for (Throwable cause = refused; cause != null; cause = cause.getCause()) {
      text.append(cause.getMessage()).append('\n');
    }
    return text.toString();
  }
}
