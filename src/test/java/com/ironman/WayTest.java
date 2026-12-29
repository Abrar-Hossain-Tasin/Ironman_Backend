package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.config.ShopTime;
import com.ironman.model.UserRole;
import com.ironman.service.NightlyCleanup;
import com.ironman.service.WayWatch;
import com.ironman.support.Api;
import com.ironman.support.Api.Answer;
import com.ironman.support.Person;
import com.ironman.support.Shop;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.beans.factory.annotation.Autowired;

/** The owner decides who sees the delivery men, and whether the shop follows them all day. */
@Isolated // it counts for everybody, and goes back at the end
class WayTest extends ApiTest {
  @Autowired
  private NightlyCleanup nightlyCleanup;
  @Autowired
  private WayWatch watch;

  @AfterEach
  void asBefore() {
    rule(true, false, "09:00", "22:00");
  }

  @Test
  void onlyTheOwnerDecidesAndTheDeliveryManHasNoSay() {
    var man = staff(UserRole.delivery_man);
    assertThat(man.api().post("/delivery/location/day-key").ok().<Boolean>read("$.following")).isFalse();
    man.api().post("/delivery/location", "latitude", 23.71, "longitude", 90.41).refused(400);
    var wish = fields(true, true, "00:00", "23:59");
    man.api().put("/admin/ways/rule", wish).refused(403);
    shop().operations().api().put("/admin/ways/rule", wish).refused(403);
    shop().owner().api().put("/admin/ways/rule", fields(true, true, "18:00", "09:00")).refused(400);

    var saved = rule(true, true, "00:00", "23:59").ok();
    assertThat(saved.<Boolean>read("$.rule.following")).isTrue();
    assertThat(saved.<List<String>>read("$.changes[*].what")).contains("following", "follow_hours");
    assertThat(man.api().post("/delivery/location/day-key").ok().text("$.key")).isNotBlank();
    shop().operations().api().get("/admin/ways").refused(403);
  }

  @Test
  void hisPhoneTellsTheWayAlsoWithoutAVisitButOnlyInTheWorkingHours() {
    rule(true, true, "00:00", "23:59").ok();
    var man = staff(UserRole.delivery_man);
    var pocket = pocket(man);
    place(pocket, 23.71).ok();
    place(pocket, 23.71).ok(); // in the same minute at the same place: once is enough
    place(pocket, 23.72).ok();
    assertThat(way(man).<List<?>>read("$.points")).hasSize(2);
    man.api().post("/delivery/location", "latitude", 23.73, "longitude", 90.41).ok();
    assertThat(way(man).<List<?>>read("$.points")).hasSize(3);

    // Yesterday's evening is over: nobody is followed at home
    var now = java.time.LocalTime.now(ShopTime.ZONE);
    boolean isMorning = now.getHour() < 12;
    rule(true, true, isMorning ? "20:00" : "00:00", isMorning ? "23:00" : "01:00").ok();
    place(pocket, 23.74).refused(401);
    man.api().post("/delivery/location", "latitude", 23.74, "longitude", 90.41).refused(400);
    assertThat(man.api().post("/delivery/location/day-key").ok().text("$.key")).isNull();
    assertThat(way(man).<List<?>>read("$.points")).hasSize(3);

    // But who is still on the way to a customer goes on, and the way of the day does not grow
    var shop = shop();
    UUID order = shop.book(customer(), shop.item(1, "Shirt", "Iron"));
    shop.give(shop.pickup(order), man).ok();
    man.api().post("/delivery/stops/" + shop.pickup(order) + "/on-my-way", "tap", Shop.tap(1)).ok();
    place(pocket, 23.75).ok();
    assertThat(shop.operations().api().get("/location/orders/" + order).ok().money("$.latitude")).isEqualByComparingTo("23.75");
    assertThat(way(man).<List<?>>read("$.points")).hasSize(3);

    rule(true, true, "00:00", "23:59").ok();
    man.api().post("/auth/logout").ok();
    place(pocket, 23.76).refused(401);
  }

  @Test
  void customersSeeHimOnlyIfTheOwnerWantsIt() {
    var shop = shop();
    var man = staff(UserRole.delivery_man);
    var customer = customer();
    UUID order = shop.book(customer, shop.item(1, "Shirt", "Iron"));
    shop.give(shop.pickup(order), man).ok();
    rule(true, true, "00:00", "23:59").ok();
    var pocket = pocket(man);
    place(pocket, 23.71).ok();
    customer.api().get("/location/orders/" + order).refused(404); // he is somewhere else
    man.api().post("/delivery/stops/" + shop.pickup(order) + "/on-my-way", "tap", Shop.tap(1)).ok();
    place(pocket, 23.72).ok(); // the key of the day is enough
    customer.api().get("/location/orders/" + order).ok();
    assertThat(visitor().get("/services/numbers").ok().<Boolean>read("$.customersSeeDeliveryMan")).isTrue();

    rule(false, true, "00:00", "23:59").ok();
    place(pocket, 23.73).ok();
    customer.api().get("/location/orders/" + order).refused(404);
    assertThat(visitor().get("/services/numbers").ok().<Boolean>read("$.customersSeeDeliveryMan")).isFalse();
    assertThat(shop.operations().api().get("/location/orders/" + order).ok().money("$.latitude")).isEqualByComparingTo("23.73");
  }

  @Test
  void theOwnerSeesWhereHeSatAndForHowLong() {
    var shop = shop();
    rule(true, true, "00:00", "23:59").ok();
    var man = staff(UserRole.delivery_man);
    String yesterday = Shop.day(-1);
    // 10:00 to 10:50 in a tea shop, with one wrong point, then he drives, nothing for half an hour, and he goes on
    for (int minute = 0; minute <= 50; minute++) {
      point(man, yesterday, 600 + minute, minute == 25 ? 23.7500 : 23.7100 + (minute % 3) * 0.0001, 12);
    }
    for (int minute = 51; minute <= 60; minute++) {
      point(man, yesterday, 600 + minute, 23.72 + minute * 0.003, 12);
    }
    point(man, yesterday, 690, 23.90, 12);
    point(man, yesterday, 691, 23.20, 900); // only a guess

    var day = way(man, yesterday);
    assertThat(day.<List<?>>read("$.stays")).hasSize(1);
    assertThat(day.<Integer>read("$.stays[0].minutes")).isEqualTo(50);
    assertThat(day.<Object>read("$.stays[0].visit")).isNull();
    assertThat(day.<List<?>>read("$.points")).hasSize(62);
    assertThat(day.<Integer>read("$.gaps[0].minutes")).isEqualTo(30);
    assertThat(day.text("$.gaps[0].reason")).isEqualTo("silent");
    List<Integer> idle = shop.owner().api().get("/admin/ways?day=" + yesterday).ok().read("$.men[?(@.id=='" + man.id() + "')].idleMinutes");
    assertThat(idle).containsExactly(50);
    shop.owner().api().get("/admin/ways?day=" + Shop.day(1)).refused(400);
    shop.owner().api().get("/admin/ways?day=" + Shop.day(-31)).refused(400);
  }

  @Test
  void whatThePhoneKeptWithoutInternetFillsTheHole() {
    rule(true, true, "00:00", "23:59").ok();
    var man = staff(UserRole.delivery_man);
    var pocket = pocket(man);
    // The first one is from before the owner switched it on, and one is there twice
    var places = List.of(later(23.71, 180), later(23.72, 0), later(23.72, 0), later(23.73, 0));
    pocket.send("POST", "/location/by-key/later", Map.of("places", places)).ok();
    int kept = db.queryForObject("select count(*) from way_points where delivery_man_id = ?", Integer.class, man.id());
    assertThat(kept).isEqualTo(2);
    pocket.send("POST", "/location/by-key/later", Map.of("places", List.of(later(123, 5)))).refused(400);
    visitor().withToken("x").send("POST", "/location/by-key/later", Map.of("places", places)).refused(401);
  }

  @Test
  void theOfficeHearsAtOnceWhenHeSwitchesItOff() {
    var shop = shop();
    rule(true, true, "00:00", "23:59").ok();
    var man = staff(UserRole.delivery_man);
    var pocket = pocket(man);
    place(pocket, 23.71).ok();
    man.api().post("/delivery/location/blocked", "reason", "not_allowed").ok(); // on the website, while his phone goes on
    assertThat(told(shop.owner(), man)).isEmpty();
    pocket.post("/location/by-key/blocked", "reason", "switched_off").ok();
    pocket.post("/location/by-key/blocked", "reason", "switched_off").ok();
    for (var person : List.of(shop.owner(), shop.operations())) {
      assertThat(told(person, man)).hasSize(1).first().asString().startsWith("The location of the phone is switched off.");
    }
    assertThat(told(man, man)).isEmpty(); // he is not asked and not told
    db.update("update way_gaps set began_at = began_at - interval '5 minutes' where delivery_man_id = ?", man.id());
    place(pocket, 23.72).ok();
    var day = way(man);
    assertThat(day.text("$.gaps[0].reason")).isEqualTo("switched_off");
    assertThat(day.<Integer>read("$.gaps[0].minutes")).isEqualTo(5);

    pocket.send("POST", "/location/by-key", Api.fields("latitude", 23.99, "longitude", 90.39, "fake", true)).ok();
    assertThat(way(man).<List<?>>read("$.points")).hasSize(2); // a made-up place is not written down
    assertThat(told(shop.owner(), man)).hasSize(1); // so soon after the first one
  }

  @Test
  void silenceIsNoticedOnceAndADayOffIsNone() {
    var shop = shop();
    rule(true, true, "00:00", "23:59").ok();
    var man = staff(UserRole.delivery_man);
    var free = staff(UserRole.delivery_man);
    place(pocket(man), 23.71).ok();
    watch.run();
    assertThat(told(shop.owner(), man)).isEmpty();
    // Late in the evening yesterday would not count as today
    if (java.time.LocalTime.now(ShopTime.ZONE).isAfter(java.time.LocalTime.of(0, 30))) {
      db.update("update way_points set found_at = found_at - interval '25 minutes' where delivery_man_id = ?", man.id());
      watch.run();
      watch.run();
      assertThat(told(shop.owner(), man)).hasSize(1).first().asString().startsWith("Nothing comes from the phone.");
      assertThat(way(man).<List<?>>read("$.gaps")).hasSize(1);
      // He has left: nothing is missing any more, and the others stand before him
      db.update("update users set is_active = false where id = ?", man.id());
      assertThat(way(man).<List<?>>read("$.gaps")).isEmpty();
      List<String> men = shop.owner().api().get("/admin/ways").ok().read("$.men[*].id");
      assertThat(men.indexOf(man.id().toString())).isGreaterThan(men.indexOf(free.id().toString()));
    }
    assertThat(told(shop.owner(), free)).isEmpty();
  }

  @Test
  void after30DaysNothingIsLeft() {
    var man = staff(UserRole.delivery_man);
    point(man, Shop.day(-31), 600, 23.71, 10);
    point(man, Shop.day(-30), 600, 23.71, 10);
    db.update("insert into way_gaps (delivery_man_id, reason, began_at) values (?, 'silent', now() - interval '32 days')", man.id());
    nightlyCleanup.run();
    assertThat(db.queryForObject("select count(*) from way_points where delivery_man_id = ?", Integer.class, man.id())).isEqualTo(1);
    assertThat(db.queryForObject("select count(*) from way_gaps where delivery_man_id = ?", Integer.class, man.id())).isZero();
  }

  private Answer rule(boolean customersSee, boolean following, String from, String until) {
    return shop().owner().api().put("/admin/ways/rule", fields(customersSee, following, from, until));
  }

  private static Map<String, Object> fields(boolean customersSee, boolean following, String from, String until) {
    return Api.fields("customersSee", customersSee, "following", following, "from", from, "until", until, "standingMinutes", 20, "reason", "For a test");
  }

  private Api pocket(Person man) {
    return visitor().withToken(man.api().post("/delivery/location/day-key").ok().text("$.key"));
  }

  private static Answer place(Api pocket, double latitude) {
    return pocket.post("/location/by-key", "latitude", latitude, "longitude", 90.39, "accuracy", 12);
  }

  private static Map<String, Object> later(double latitude, int secondsAgo) {
    return Api.fields("latitude", latitude, "longitude", 90.39, "accuracy", 12, "secondsAgo", secondsAgo);
  }

  private Answer way(Person man) {
    return way(man, Shop.day(0));
  }

  private Answer way(Person man, String day) {
    return shop().owner().api().get("/admin/ways/" + man.id() + "?day=" + day).ok();
  }

  private void point(Person man, String day, int minute, double latitude, int accuracy) {
    db.update("insert into way_points (delivery_man_id, latitude, longitude, accuracy, found_at) values (?, ?, 90.39, ?, ((?::date + make_interval(mins => ?)) at time zone 'Asia/Dhaka'))",
        man.id(), latitude, accuracy, day, minute);
  }

  private static List<String> told(Person person, Person about) {
    return person.api().get("/notifications").ok().read("$[?(@.title=='No location from " + about.name() + "')].body");
  }
}
