package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.ironman.model.UserRole;
import com.ironman.service.LocationService;
import com.ironman.service.NightlyCleanup;
import com.ironman.support.Api;
import com.ironman.support.Api.Answer;
import com.ironman.support.Person;
import com.ironman.support.Shop;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authorization.AuthorizationDeniedException;

class LiveLocationTest extends ApiTest {
  @Autowired
  private NightlyCleanup nightlyCleanup;
  @Autowired
  private LocationService locationService;

  @Test
  void theCustomerSeesTheDeliveryManOnTheWay() throws Exception {
    var shop = shop();
    // A delivery man of his own, because everybody has only one place at a time
    var delivery = staff(UserRole.delivery_man);
    var customer = customer();
    UUID order = shop.book(customer, shop.item(1, "Shirt", "Iron"));
    UUID stop = shop.pickup(order);
    shop.give(stop, delivery).ok();
    send(delivery, order, 23.78).refused(400); // not on the way yet
    delivery.api().post("/delivery/stops/" + stop + "/on-my-way", "tap", Shop.tap(0)).ok();
    try (var lines = stream(customer, order).body()) { // the answer begins before he has sent a place
      send(delivery, order, 23.78).ok();
      assertThat(next(lines.iterator())).contains("23.78");
    }
    assertThat(customer.api().get("/location/orders/" + order).ok().money("$.latitude")).isEqualByComparingTo("23.78");
    customer().api().get("/location/orders/" + order).refused(404);
    send(shop.otherDelivery(), order, 23.0).refused(400);
    assertThat(shop.operations().api().get("/location/all").ok().text()).contains(delivery.id().toString());

    var stream = stream(customer, order);
    assertThat(stream.statusCode()).isEqualTo(200);
    // Packed by a server in between, the next place would not arrive
    assertThat(stream.headers().firstValue("Cache-Control").orElse("")).contains("no-transform");
    try (var lines = stream.body()) {
      var reader = lines.iterator();
      assertThat(next(reader)).contains("23.78");
      send(delivery, order, 23.79).ok();
      assertThat(next(reader)).contains("23.79");
    }

    try (var lines = stream(customer, order).body()) {
      var reader = lines.iterator();
      assertThat(next(reader)).contains("23.79");
      delivery.api().post("/delivery/stops/" + stop + "/arrived", "tap", Shop.tap(0)).ok();
      send(delivery, order, 23.801).ok(); // at the door: not for the customer any more
      delivery.api().post("/delivery/stops/" + stop + "/one-step-back", "tap", Shop.tap(0)).ok();
      send(delivery, order, 23.802).ok();
      assertThat(next(reader)).contains("23.802");
    }
  }

  /** A stream that ends goes through the security rules once more, without the sign-in. That was an "Access Denied" in the log each time. */
  @Test
  void aMapThatIsClosedLeavesNoErrorInTheLog() throws Exception {
    var shop = shop();
    var man = staff(UserRole.delivery_man);
    var customer = customer();
    UUID order = shop.book(customer, shop.item(1, "Shirt", "Iron"));
    shop.give(shop.pickup(order), man).ok();
    onTheWay(shop, man, order, 1);
    send(man, order, 23.78).ok();

    var server = (Logger) LoggerFactory.getLogger("org.apache.catalina");
    var log = new ListAppender<ILoggingEvent>();
    log.start();
    server.addAppender(log);
    try {
      // The customer closes the page. The backend notices it with one of the next places
      try (var lines = stream(customer, order).body()) {
        assertThat(next(lines.iterator())).contains("23.78");
      }
      for (int step = 1; step <= 5; step++) {
        send(man, order, 23.78 + step / 1000.0).ok();
      }
      // And the backend ends one itself
      try (var lines = stream(customer, order).body()) {
        var reader = lines.iterator();
        assertThat(next(reader)).contains("23.785");
        locationService.endStreams();
        reader.forEachRemaining(line -> assertThat(line).doesNotStartWith("data:"));
      }
    } finally {
      server.detachAppender(log);
    }
    // Other tests run at the same time, so only what belongs to this counts
    assertThat(log.list).filteredOn(line -> line.getLevel() == Level.ERROR && line.getThrowableProxy() != null)
        .extracting(line -> line.getThrowableProxy().getClassName()).doesNotContain(AuthorizationDeniedException.class.getName());
    visitor().get("/location/orders/" + order + "/stream").refused(401); // still only with a sign-in
  }

  /** No page is open then, only a key that is good for nothing else. */
  @Test
  void aPhoneInThePocketGoesOnUntilHeHasArrived() {
    var shop = shop();
    var man = staff(UserRole.delivery_man);
    var customer = customer();
    UUID order = shop.book(customer, shop.item(1, "Shirt", "Iron"));
    var visit = "/delivery/stops/" + shop.pickup(order);
    shop.give(shop.pickup(order), man).ok();
    man.api().post("/delivery/location/key", "orderId", order).refused(400); // not on the way yet
    man.api().post(visit + "/on-my-way", "tap", Shop.tap(1)).ok();
    shop.otherDelivery().api().post("/delivery/location/key", "orderId", order).refused(400); // somebody else's visit

    var key = man.api().post("/delivery/location/key", "orderId", order).ok();
    assertThat(java.time.Instant.parse(key.text("$.until"))).isBetween(java.time.Instant.now().plusSeconds(3 * 3600 - 60), java.time.Instant.now().plusSeconds(3 * 3600 + 60));
    var pocket = visitor().withToken(key.text("$.key"));
    byKey(pocket, 23.71).ok();
    assertThat(customer.api().get("/location/orders/" + order).ok().money("$.latitude")).isEqualByComparingTo("23.71");
    byKey(pocket, 123).refused(400);

    // It opens nothing else, and nothing else opens this
    for (String page : List.of("/notifications", "/delivery/stops", "/orders/" + order)) {
      pocket.get(page).refused(401);
    }
    pocket.send("POST", visit + "/arrived", Map.of("tap", Shop.tap(0))).refused(401);
    byKey(visitor().withToken(key.text("$.key") + "x"), 23.72).refused(401);
    byKey(visitor().withToken(man.api().cookies().get("ironman_access_token")), 23.72).refused(401);
    byKey(visitor(), 23.72).refused(400);

    man.api().post(visit + "/arrived", "tap", Shop.tap(0)).ok();
    byKey(pocket, 23.73).refused(401);
    man.api().post(visit + "/one-step-back", "tap", Shop.tap(0)).ok(); // tapped too early
    byKey(pocket, 23.74).ok();

    man.api().post("/auth/logout").ok();
    byKey(pocket, 23.75).refused(401);
    assertThat(customer.api().get("/location/orders/" + order).ok().money("$.latitude")).isEqualByComparingTo("23.74");
  }

  /** The map of the office shows who is out there now, not where somebody was an hour ago, nor somebody who has left. */
  @Test
  void theOfficeMapShowsOnlyFreshPlacesOfMenWhoStillWorkHere() throws Exception {
    var shop = shop();
    var stays = staff(UserRole.delivery_man);
    var leaves = staff(UserRole.delivery_man);
    var quiet = staff(UserRole.delivery_man);
    for (var man : List.of(stays, leaves, quiet)) {
      UUID order = shop.book(customer(), shop.item(1, "Shirt", "Iron"));
      shop.give(shop.pickup(order), man).ok();
      onTheWay(shop, man, order, 1);
      send(man, order, 23.78).ok();
      assertThat(seenByOffice(shop, man).<List<?>>read("$")).hasSize(1);
    }
    shop.owner().api().put("/auth/admin/staff/" + leaves.id() + "/deactivate", "reason", "Test").ok();
    db.update("update delivery_locations set updated_at = now() - interval '6 minutes' where delivery_man_id = ?", quiet.id());

    assertThat(seenByOffice(shop, stays).<List<?>>read("$")).hasSize(1);
    assertThat(seenByOffice(shop, leaves).<List<?>>read("$")).isEmpty();
    assertThat(seenByOffice(shop, quiet).<List<?>>read("$")).isEmpty();
  }

  @Test
  void whenTheVisitIsWithSomebodyElseOrTheAccountIsOffTheKeyIsWorthNothing() {
    var shop = shop();
    var man = staff(UserRole.delivery_man);
    UUID order = shop.book(customer(), shop.item(1, "Shirt", "Iron"));
    UUID other = shop.book(customer(), shop.item(1, "Shirt", "Iron"));
    shop.give(shop.pickup(order), man).ok();
    shop.give(shop.pickup(other), man).ok();
    var pocket = onTheWay(shop, man, order, 1);
    byKey(pocket, 23.71).ok();
    var next = onTheWay(shop, man, other, 0); // he goes somewhere else first
    byKey(pocket, 23.71).refused(401);
    byKey(next, 23.71).ok();
    shop.owner().api().put("/auth/admin/staff/" + man.id() + "/deactivate", "reason", "Test").ok();
    byKey(next, 23.71).refused(401);
  }

  /** His place is for the way to this customer. Before and after it is nobody's business. */
  @Test
  void whenTheVisitIsOverTheCustomerSeesHisPlaceNoMore() {
    var shop = shop();
    var man = staff(UserRole.delivery_man);
    var customer = customer();
    UUID order = shop.book(customer, shop.item(1, "Shirt", "Iron"));
    shop.give(shop.pickup(order), man).ok();
    onTheWay(shop, man, order, 1);
    send(man, order, 23.78).ok();
    assertThat(seenByOffice(shop, man).text("$[0].orderId")).isEqualTo(order.toString());
    assertThat(customer.api().get("/location/orders/" + order).ok().money("$.latitude")).isEqualByComparingTo("23.78");

    // At the door the customer sees him himself. The office still sees where he is, until the count
    man.api().post("/delivery/stops/" + shop.pickup(order) + "/arrived", "tap", Shop.tap(0)).ok();
    customer.api().get("/location/orders/" + order).refused(404);
    assertThat(shop.operations().api().get("/location/orders/" + order).ok().money("$.latitude")).isEqualByComparingTo("23.78");
    send(man, order, 23.781).ok();
    customer.api().get("/location/orders/" + order).refused(404);
    assertThat(seenByOffice(shop, man).text("$[0].orderId")).isEqualTo(order.toString());

    man.api().post("/delivery/stops/" + shop.pickup(order) + "/count", shop.count(order, 60, 1)).ok();
    customer.api().get("/location/orders/" + order).refused(404);
    send(man, order, 23.79).refused(400);
    man.api().post("/delivery/location", "latitude", 23.79, "longitude", 90.41).refused(400); // and never without a visit
    var last = seenByOffice(shop, man);
    assertThat(last.text("$[0].orderId")).isNull();
    assertThat(last.money("$[0].latitude")).isEqualByComparingTo("23.781");

    db.update("update delivery_locations set updated_at = now() - interval '4 hours' where delivery_man_id = ?", man.id());
    nightlyCleanup.run();
    assertThat(seenByOffice(shop, man).<List<?>>read("$")).isEmpty();
  }

  /** Two delivery men in the same order, on two days. */
  @Test
  void theNextDeliveryManOfTheSameOrderIsTheOneThatTheCustomerSees() {
    var shop = shop();
    var first = staff(UserRole.delivery_man);
    var customer = customer();
    UUID order = shop.book(customer, shop.item(1, "Shirt", "Iron"));
    UUID visit = shop.pickup(order);
    shop.give(visit, first).ok();
    onTheWay(shop, first, order, 2);
    send(first, order, 23.71).ok();
    first.api().post("/delivery/stops/" + visit + "/one-step-back", "tap", Shop.tap(1)).ok();
    customer.api().get("/location/orders/" + order).refused(404);
    var second = staff(UserRole.delivery_man);
    shop.give(visit, second).ok();
    onTheWay(shop, second, order, 0);
    send(second, order, 23.72).ok();
    assertThat(customer.api().get("/location/orders/" + order).ok().text("$.deliveryManName")).isEqualTo(second.name());
  }

  @Test
  void theCustomerHearsOnceThatHeIsNear() {
    var shop = shop();
    var man = staff(UserRole.delivery_man);
    var customer = customer();
    UUID address = shop.address(customer);
    db.update("update addresses set latitude = 23.75, longitude = 90.39 where id = ?", address);
    UUID order = shop.tryToBook(customer, null, new Shop.Visits(address, Shop.day(2), 1, Shop.day(6), 2), shop.item(1, "Shirt", "Iron")).ok().id();
    shop.give(shop.pickup(order), man).ok();
    var pocket = onTheWay(shop, man, order, 0);
    byKey(pocket, 23.752).ok(); // he starts around the corner, and "on the way" was only just told
    assertThat(near(customer)).isEmpty();
    man.api().post("/delivery/stops/" + shop.pickup(order) + "/one-step-back", "tap", Shop.tap(0)).ok();

    pocket = onTheWay(shop, man, order, 3);
    byKey(pocket, 23.76).ok(); // more than a kilometre
    pocket.send("POST", "/location/by-key", Api.fields("latitude", 23.752, "longitude", 90.39, "accuracy", 900)).ok(); // only a guess
    assertThat(near(customer)).isEmpty();
    byKey(pocket, 23.754).ok();
    byKey(pocket, 23.752).ok();
    assertThat(near(customer)).containsExactly(man.name() + " is almost at your door");
    assertThat(customer.api().get("/notifications").ok().text()).contains("Less than 500 metres to go.");
  }

  private static List<String> near(Person customer) {
    return customer.api().get("/notifications").ok().read("$[?(@.kind=='near')].title");
  }

  /** He taps "On my way" so many minutes ago, and his app gets the key for the pocket. */
  private Api onTheWay(Shop shop, Person man, UUID order, int minutesAgo) {
    man.api().post("/delivery/stops/" + shop.pickup(order) + "/on-my-way", "tap", Shop.tap(minutesAgo)).ok();
    return visitor().withToken(man.api().post("/delivery/location/key", "orderId", order).ok().text("$.key"));
  }

  private static Answer byKey(Api phone, double latitude) {
    return phone.post("/location/by-key", "latitude", latitude, "longitude", 90.39, "accuracy", 12);
  }

  private static Answer seenByOffice(Shop shop, Person man) {
    var all = shop.operations().api().get("/location/all").ok();
    List<Object> his = all.read("$[?(@.deliveryManId=='" + man.id() + "')]");
    return new Answer(all.request(), all.status(), all.headers(), Api.json(his).getBytes(java.nio.charset.StandardCharsets.UTF_8));
  }

  private static HttpResponse<Stream<String>> stream(Person customer, UUID order) throws Exception {
    return HttpClient.newHttpClient().sendAsync(
        customer.api().request("/location/orders/" + order + "/stream").header("Accept", "text/event-stream").build(),
        BodyHandlers.ofLines()).get(5, TimeUnit.SECONDS);
  }

  private static Answer send(Person delivery, UUID order, double latitude) {
    return delivery.api().post("/delivery/location", "latitude", latitude, "longitude", 90.41, "accuracy", 12, "orderId", order);
  }

  private static String next(java.util.Iterator<String> lines) {
    String line = lines.next();
    while (!line.startsWith("data:")) {
      line = lines.next();
    }
    return line;
  }
}
