package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
      "select * from flyway_schema_history", "set role ironman_owner", "delete from change_log"})
  void aMistakeInTheBackendCannotDestroyHistory(String mistake) {
    assertThatThrownBy(() -> db.execute(mistake)).isInstanceOf(DataAccessException.class);
  }

  @Test
  void aRefusedRowIsNotShown() {
    var person = customer();
    assertThatThrownBy(() -> db.update("""
        insert into users (full_name, email, phone, password_hash) values ('Second', ?, '+8801999999999', ?)""",
        person.email(), "secret-hash"))
        .hasMessageContaining("users_email")
        .satisfies(refused -> assertThat(everything(refused)).doesNotContain(person.email(), "secret-hash"));
  }

  @Test
  void whoIsSecondAtTheSameMomentGetsAnAnswerAndNoServerError() {
    var phones = IntStream.range(0, 8).mapToObj(i -> newPhone()).toList();
    var codes = phones.stream().map(this::phoneCode).toList();
    var sameAddress = IntStream.range(0, 8).parallel().mapToObj(i -> visitor().post("/auth/register", "fullName", "Same address",
        "phone", phones.get(i), "code", codes.get(i), "email", "same@test.local", "password", PASSWORD).status()).toList();
    assertThat(sameAddress).allMatch(state -> List.of(200, 400, 409).contains(state)).containsOnlyOnce(200);

    String phone = newPhone();
    String code = phoneCode(phone);
    var twoTaps = IntStream.range(0, 8).parallel().mapToObj(i -> visitor().post("/auth/register", "fullName", "Two taps",
        "phone", phone, "code", code, "password", PASSWORD).status()).toList();
    assertThat(twoTaps).allMatch(state -> List.of(200, 400).contains(state)).containsOnlyOnce(200);
  }

  /** The way back is planned from 16 to 20 o'clock. From when on is the order in the list of problems? */
  @ParameterizedTest
  @CsvSource({
      "delivery, ironing, false, 12:00", // four hours before, there is still time to find out why
      "delivery, ironing, true, 15:00",  // four hours before, work for the same day has only just begun
      "delivery, ready, true, 20:00",    // it is finished, so only the delivery man can be late
      "delivery, out_for_delivery, true, 20:00",
      "delivery, picked_up, true, 15:00",
      "pickup, booked, true, 20:00"})
  void workForTheSameDayIsLateOneHourBeforeTheReturn(String kind, String status, boolean sameDay, String since) {
    assertThat(db.queryForObject("""
        select to_char(late_since(?, ?, date '2026-12-28', time '16:00', time '20:00', ?) at time zone 'Asia/Dhaka', 'YYYY-MM-DD HH24:MI')""",
        String.class, kind, status, sameDay)).isEqualTo("2026-12-28 " + since);
  }

  private static String everything(Throwable refused) {
    var text = new StringBuilder();
    for (Throwable cause = refused; cause != null; cause = cause.getCause()) {
      text.append(cause.getMessage()).append('\n');
    }
    return text.toString();
  }
}
