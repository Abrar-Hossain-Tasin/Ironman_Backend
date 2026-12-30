package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.config.ShopTime;
import com.ironman.model.UserRole;
import com.ironman.support.Api;
import com.ironman.support.Api.Answer;
import com.ironman.support.Person;
import com.ironman.support.Shop;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.postgresql.PGConnection;

/** What a delivery man does at a door, and how the bags come into the shop. */
class DoorTest extends ApiTest {

  /** The example of the plan: 5 × 20 + 40 = 140 was booked, 4 × 20 + 40 = 120 is the bill. */
  @Test
  void fourShirtsInsteadOfFiveCost120TakaAfterTheYes() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.book(customer, shop.item(5, "Shirt", "Iron", "hanger", "Old stain"));
    shop.operations().api().post("/admin/orders/" + order + "/notes", "body", "Use the side gate").ok();
    UUID stop = pickup(order);
    var man = shop.delivery().api();

    var seen = man.get("/delivery/stops/" + stop).ok();
    assertThat(seen.text("$.stop.place.contactPhone")).isEqualTo(customer.phone());
    assertThat(seen.text("$.lines[0].notes")).isEqualTo("Old stain");
    assertThat(seen.<List<String>>read("$.notes")).containsExactly("Use the side gate");
    assertThat(seen.<Integer>read("$.pieces")).isEqualTo(5);
    assertThat(seen.text("$.lines[0].counted")).isNull();
    man.post("/delivery/stops/" + stop + "/on-my-way", "tap", Shop.tap(12)).ok();
    assertThat(shop.seenBy(customer, order).text("$.status")).isEqualTo("on_the_way_to_pickup");
    customer.api().patch("/orders/" + order + "/reschedule", "pickup", Api.fields("day", Shop.day(12), "windowId", 1)).refused(400);
    man.post("/delivery/stops/" + stop + "/arrived", "tap", Shop.tap(2)).ok();

    man.post("/delivery/stops/" + stop + "/count", shop.count(order, 140, 4)).refused(400); // the old total was on the screen
    assertThat(shop.seenBy(customer, order).text("$.count")).isNull();
    var done = man.post("/delivery/stops/" + stop + "/count", shop.count(order, 120, 4)).ok();
    assertThat(done.text("$.stop.state")).isEqualTo("done");

    var after = shop.seenBy(customer, order);
    assertThat(after.text("$.status")).isEqualTo("picked_up");
    assertThat(after.money("$.servicesTotal")).isEqualByComparingTo("80");
    assertThat(after.money("$.totalAmount")).isEqualByComparingTo("120");
    assertThat(after.<Integer>read("$.pieces")).isEqualTo(4);
    assertThat(after.<Integer>read("$.items[0].quantity")).isEqualTo(5);
    assertThat(after.<Integer>read("$.items[0].counted")).isEqualTo(4);
    assertThat(after.money("$.items[0].subtotal")).isEqualByComparingTo("80");
    assertThat(after.text("$.count.agreedName")).isEqualTo("Neighbour Mina");
    assertThat(after.text("$.count.countedBy")).isEqualTo(shop.delivery().name());
    assertThat(after.<Boolean>read("$.canCancel")).isFalse();
    assertThat(db.queryForObject("select count(*) from pieces where order_id = ? and price = 20", Integer.class, order)).isEqualTo(4);
    assertThat(db.queryForObject("select count(*) from piece_places where order_id = ? and place = 'with_delivery_man_to_shop' and person_id = ?",
        Integer.class, order, shop.delivery().id())).isEqualTo(4);
    // Both have it in writing, and the office knows that the count was another one
    assertThat(customer.api().get("/notifications").ok().text()).contains("4 pieces, BDT 120", "Neighbour Mina");
    assertThat(shop.operations().api().get("/notifications").ok().text()).contains("4 instead of 5");
    man.post("/delivery/stops/" + stop + "/count", shop.count(order, 120, 4)).refused(400); // a second count
  }

  @Test
  void theSameTapCountsOnceHoweverOftenItIsSent() throws Exception {
    var shop = shop();
    UUID order = shop.book(customer(), shop.item(3, "Shirt", "Iron"));
    var path = "/delivery/stops/" + pickup(order) + "/count";
    var body = shop.count(order, 100, 3);
    var phone = shop.delivery().api();
    phone.get("/auth/csrf").ok();
    var others = List.of(phone.copy(), phone.copy(), phone.copy());
    var pool = Executors.newFixedThreadPool(3);
    for (var answer : pool.invokeAll(others.stream().<Callable<Answer>>map(api -> () -> api.post(path, body)).toList())) {
      assertThat(answer.get().ok().text("$.stop.state")).isEqualTo("done");
    }
    pool.shutdown();
    assertThat(db.queryForObject("select count(*) from pieces where order_id = ?", Integer.class, order)).isEqualTo(3);
    assertThat(db.queryForObject("select count(*) from counts where order_id = ?", Integer.class, order)).isEqualTo(1);
    // The number of a tap belongs to one visit
    UUID other = shop.book(customer(), shop.item(3, "Shirt", "Iron"));
    var stolen = new LinkedHashMap<>(shop.count(other, 100, 3));
    stolen.put("tap", body.get("tap"));
    phone.post("/delivery/stops/" + pickup(other) + "/count", stolen).refused(400);
  }

  @Test
  void aCountNeedsEveryLineAYesAndABagNumberOfItsOwn() {
    var shop = shop();
    var man = shop.delivery().api();
    UUID order = shop.book(customer(), shop.item(2, "Shirt", "Wash+Iron"), shop.item(1, "Suit (coat and trousers)", "Dry Clean"));
    var path = "/delivery/stops/" + pickup(order) + "/count";
    man.post(path, changed(shop.count(order, 500, 2, 1), "lines", List.of(shop.count(order, 500, 2, 1).get("lines")).subList(0, 0))).refused(400);
    var oneLine = new LinkedHashMap<>(shop.count(order, 500, 2, 1));
    oneLine.put("lines", ((List<?>) oneLine.get("lines")).subList(0, 1));
    man.post(path, oneLine).refused(400);
    man.post(path, shop.count(order, 40, 0, 0)).refused(400);
    man.post(path, changed(shop.count(order, 500, 2, 1), "agreedName", " ")).refused(400);
    man.post(path, changed(shop.count(order, 500, 2, 1), "agreedHow", "slip")).refused(400); // without its number
    man.post(path, changed(shop.count(order, 500, 2, 1), "agreedHow", "call")).refused(400);
    man.post(path, changed(shop.count(order, 500, 2, 1), "bagNumber", "17/4")).refused(400);
    var slip = changed(changed(changed(shop.count(order, 500, 2, 1), "agreedHow", "slip"), "slipNumber", "s-77"), "bagNumber", "Bag-A");
    man.post(path, slip).ok();

    UUID next = shop.book(customer(), shop.item(1, "Shirt", "Iron"));
    var nextPath = "/delivery/stops/" + pickup(next) + "/count";
    var sameSlip = changed(changed(shop.count(next, 60, 1), "agreedHow", "slip"), "slipNumber", "S-77");
    assertThat(man.post(nextPath, sameSlip).refused(409).text("$.rule")).isEqualTo("slip_number_once");
    assertThat(man.post(nextPath, changed(shop.count(next, 60, 1), "bagNumber", "bag-a")).refused(409).text("$.detail")).contains("bag number");
    assertThat(db.queryForObject("select count(*) from pieces where order_id = ?", Integer.class, next)).isZero(); // nothing of it stays
    shop.receive(order).ok();
    man.post(nextPath, changed(shop.count(next, 60, 1), "bagNumber", "bag-a")).refused(409); // not opened yet
    shop.open(order, 2, 1).ok();
    man.post(nextPath, changed(shop.count(next, 60, 1), "bagNumber", "bag-a")).ok();
  }

  @Test
  void theCustomerGivesMoreThanWasBooked() {
    var shop = shop();
    var customer = customer();
    var man = shop.delivery().api();
    // Booked for the day after tomorrow, back two days later. Two shirts more and a pair of trousers: 7 × 20 + 1 × 20 (iron)
    UUID order = shop.tryToBook(customer, null, new Shop.Visits(shop.address(customer), Shop.day(1), 1, Shop.day(2), 2), shop.item(5, "Shirt", "Iron")).ok().id();
    var path = "/delivery/stops/" + pickup(order) + "/count";
    var trousers = shop.item(2, "Pant", "Iron");
    var price = customer.api().post("/orders/quote", "items", List.of(trousers)).ok().money("$.servicesTotal");
    var total = price.add(new BigDecimal(7 * 20 + 40));
    var suit = changed(shop.count(order, 580, 7), "more", List.of(shop.item(1, "Suit (coat and trousers)", "Dry Clean")));
    assertThat(man.post(path, suit).refused(400).text("$.detail")).contains("3 days"); // the return is earlier
    man.post(path, changed(shop.count(order, total, 7), "more", List.of(trousers))).ok();
    var after = shop.seenBy(customer, order);
    assertThat(after.<Integer>read("$.pieces")).isEqualTo(9);
    assertThat(after.money("$.totalAmount")).isEqualByComparingTo(total);
    assertThat(after.<List<Integer>>read("$.items[*].quantity")).containsExactly(5, 0);
    assertThat(after.<List<Integer>>read("$.items[*].counted")).containsExactly(7, 2);
  }

  @Test
  void theCouponFollowsTheCount() {
    var shop = shop();
    shop.owner().api().post("/admin/coupons", "code", "DOOR10", "discountType", "percent", "discountValue", 10, "minOrderAmount", 100,
        "maxUsesPerUser", 5).ok();
    var man = shop.delivery().api();
    var customer = customer();
    // 10 × 20 + 40 − 20 = 220. Six shirts: 120 + 40 − 12 = 148
    UUID order = shop.tryToBook(customer, "DOOR10", shop.item(10, "Shirt", "Iron")).ok().id();
    assertThat(man.get("/delivery/stops/" + pickup(order)).ok().money("$.numbers.coupon.discountValue")).isEqualByComparingTo("10");
    man.post("/delivery/stops/" + pickup(order) + "/count", shop.count(order, 148, 6)).ok();
    assertThat(shop.seenBy(customer, order).money("$.discountAmount")).isEqualByComparingTo("12");
    // Below the smallest order of the coupon: 80 + 40
    UUID small = shop.tryToBook(customer, "DOOR10", shop.item(5, "Shirt", "Iron")).ok().id();
    man.post("/delivery/stops/" + pickup(small) + "/count", shop.count(small, 120, 4)).ok();
    assertThat(shop.seenBy(customer, small).money("$.discountAmount")).isEqualByComparingTo("0");
  }

  /** At the wrong house, or too early. The customer has read "on the way", so the customer also reads that it is not true. */
  @Test
  void aTapByMistakeIsTakenBackOneStepAtATime() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.book(customer, shop.item(5, "Shirt", "Iron"));
    var sohel = staff(UserRole.delivery_man); // nobody else sends him to another door in the meantime
    shop.give(pickup(order), sohel).ok();
    var man = sohel.api();
    var path = "/delivery/stops/" + pickup(order);
    man.post(path + "/one-step-back", "tap", Shop.tap(9)).ok(); // nothing to take back
    man.post(path + "/on-my-way", "tap", Shop.tap(8)).ok();
    man.post(path + "/arrived", "tap", Shop.tap(6)).ok();

    var back = man.post(path + "/one-step-back", "tap", Shop.tap(5)).ok();
    assertThat(back.text("$.stop.state")).isEqualTo("on_the_way");
    assertThat(back.text("$.stop.arrivedAt")).isNull();
    assertThat(titles(customer)).noneMatch(title -> title.startsWith("Not on the way yet"));

    Map<String, Object> last = Map.of("tap", Shop.tap(4));
    back = man.send("POST", path + "/one-step-back", last).ok();
    assertThat(man.send("POST", path + "/one-step-back", last).ok().text("$.stop.state")).isEqualTo("planned"); // the phone sends it again
    assertThat(back.text("$.stop.onTheWayAt")).isNull();
    assertThat(shop.seenBy(customer, order).text("$.status")).isEqualTo("pickup_planned");
    assertThat(titles(customer)).filteredOn(title -> title.startsWith("Not on the way yet")).hasSize(1);
    assertThat(customer.api().get("/notifications").ok().text()).contains(sohel.name() + " tapped by mistake", "Your time stays as it was: ");

    // He really goes now, and after the count there is no way back
    man.post(path + "/on-my-way", "tap", Shop.tap(3)).ok();
    man.post(path + "/count", shop.count(order, 140, 5)).ok();
    man.post(path + "/one-step-back", "tap", Shop.tap(0)).refused(400);
    customer.api().post(path + "/one-step-back", "tap", Shop.tap(0)).refused(403);
  }

  /** He goes to somebody else first. Who has read "on the way" does not wait at the door for nothing. */
  @Test
  void theFirstCustomerHearsThatHeGoesToAnotherOneFirst() {
    var shop = shop();
    var first = customer();
    var second = customer();
    var sohel = staff(UserRole.delivery_man);
    UUID one = pickup(shop.book(first, shop.item(1, "Shirt", "Iron")));
    UUID other = pickup(shop.book(second, shop.item(1, "Shirt", "Iron")));
    shop.give(one, sohel).ok();
    shop.give(other, sohel).ok();
    var man = sohel.api();
    man.post("/delivery/stops/" + one + "/on-my-way", "tap", Shop.tap(4)).ok();
    Map<String, Object> goes = Map.of("tap", Shop.tap(2));
    man.send("POST", "/delivery/stops/" + other + "/on-my-way", goes).ok();
    man.send("POST", "/delivery/stops/" + other + "/on-my-way", goes).ok(); // the phone sends it again
    assertThat(titles(first)).filteredOn(title -> title.startsWith("Not on the way yet")).hasSize(1);
    assertThat(first.api().get("/notifications").ok().text()).contains(sohel.name() + " goes to another customer first.", "Your time stays as it was: ");
    assertThat(titles(second)).contains(sohel.name() + " is on the way to you").noneMatch(title -> title.startsWith("Not on the way yet"));
  }

  /** U21: two orders of one customer. "He goes to another customer first" is wrong for the same door. */
  @Test
  void twoOrdersAtOneDoorAreOneWay() {
    var shop = shop();
    var customer = customer();
    var sohel = staff(UserRole.delivery_man);
    UUID one = pickup(shop.book(customer, shop.item(1, "Shirt", "Iron")));
    UUID other = pickup(shop.book(customer, shop.item(2, "Shirt", "Iron")));
    shop.give(one, sohel).ok();
    shop.give(other, sohel).ok();
    var man = sohel.api();
    man.post("/delivery/stops/" + one + "/on-my-way", "tap", Shop.tap(4)).ok();
    man.post("/delivery/stops/" + other + "/on-my-way", "tap", Shop.tap(2)).ok();
    assertThat(titles(customer)).noneMatch(title -> title.startsWith("Not on the way yet"));
    assertThat(db.queryForList("select state::text from stops where id in (?, ?)", String.class, one, other)).containsOnly("on_the_way");
  }

  private static List<String> titles(Person person) {
    return person.api().get("/notifications").ok().read("$[*].title");
  }

  /** "A customer says that nobody came. The office opens the stop and reads the time, the place and two calls." */
  @Test
  void nobodyHomeKeepsTheTimeThePlaceAndBothCalls() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.book(customer, shop.item(5, "Shirt", "Iron"));
    UUID stop = pickup(order);
    yesterday(stop);
    var man = shop.delivery().api();
    var path = "/delivery/stops/" + stop;
    man.post(path + "/nobody-home", nobodyHome("10:31", "10:33", "10:36")).refused(400); // not there yet
    man.post(path + "/on-my-way", "tap", at("10:20")).ok();
    man.post(path + "/arrived", "tap", at("10:30")).ok();
    man.post(path + "/nobody-home", nobodyHome("10:31", null, "10:36")).refused(400);
    assertThat(man.post(path + "/nobody-home", nobodyHome("10:31", "10:31", "10:36")).refused(400).text("$.detail")).contains("one minute between");
    assertThat(man.post(path + "/nobody-home", nobodyHome("10:31", "10:33", "10:34")).refused(400).text("$.detail")).contains("5 minutes");
    assertThat(man.post(path + "/nobody-home", nobodyHome("10:31", "10:33", "10:36")).ok().text("$.stop.state")).isEqualTo("nobody_home");

    var office = shop.operations().api().get("/orders/" + order).ok();
    assertThat(office.text("$.status")).isEqualTo("booked");
    assertThat(clock(office.text("$.missedVisits[0].arrivedAt"))).isEqualTo("10:30");
    assertThat(clock(office.text("$.missedVisits[0].firstCallAt"))).isEqualTo("10:31");
    assertThat(clock(office.text("$.missedVisits[0].secondCallAt"))).isEqualTo("10:33");
    assertThat(clock(office.text("$.missedVisits[0].finishedAt"))).isEqualTo("10:36");
    assertThat(office.money("$.missedVisits[0].place.stoodAtLatitude")).isEqualByComparingTo("23.75");
    assertThat(shop.accounts().api().get("/orders/" + order).ok().text()).doesNotContain("23.75");
    assertThat(shop.operations().api().get("/notifications").ok().text()).contains("Nobody home: " + office.text("$.orderNumber"));
    assertThat(customer.api().get("/notifications").ok().text()).contains("it is free");
    assertThat(customer.api().get("/orders/" + order + "/tracking").ok().<List<String>>read("$[*].status")) // booked today, missed yesterday
        .containsExactlyInAnyOrder("booked", "pickup_planned", "on_the_way_to_pickup", "nobody_home");
    man.post(path + "/arrived", "tap", Shop.tap(0)).refused(404); // that was yesterday
  }

  /** The second trip is free, the third one costs 40 taka, and the customer sees that first. */
  @Test
  void theThirdTripCosts40TakaButNotWhenItWasTheShopsFault() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.book(customer, shop.item(5, "Shirt", "Iron"));
    miss(order, "10:30");
    customer.api().patch("/orders/" + order + "/reschedule", "delivery", Api.fields("day", Shop.day(20), "windowId", 1)).ok();

    assertThat(shop.seenBy(customer, order).money("$.nextPickupCost")).isEqualByComparingTo("0");
    goAgain(customer, order, 0).ok();
    var second = shop.seenBy(customer, order);
    assertThat(second.<Integer>read("$.pickup.tripNumber")).isEqualTo(2);
    assertThat(shop.delivery().api().get("/delivery/stops/" + pickup(order)).ok().text("$.missedBefore")).isEqualTo("nobody_home"); // he reads why somebody comes again
    assertThat(second.text("$.status")).isEqualTo("pickup_planned");
    assertThat(second.text("$.pickup.place.addressLine1")).isEqualTo("House 7, Road 3");
    assertThat(second.money("$.totalAmount")).isEqualByComparingTo("140");

    miss(order, "13:00"); // the window was over at 12
    assertThat(shop.seenBy(customer, order).<Boolean>read("$.missedVisits[1].shopAtFault")).isTrue();
    assertThat(shop.seenBy(customer, order).money("$.nextPickupCost")).isEqualByComparingTo("0");
    goAgain(customer, order, 0).ok();
    miss(order, "10:10");
    assertThat(shop.seenBy(customer, order).money("$.nextPickupCost")).isEqualByComparingTo("40");
    assertThat(goAgain(customer, order, 0).refused(400).text("$.detail")).contains("BDT 40.");
    goAgain(customer, order, 40).ok();
    var fourth = shop.seenBy(customer, order);
    assertThat(fourth.money("$.extraTripCharge")).isEqualByComparingTo("40");
    assertThat(fourth.money("$.totalAmount")).isEqualByComparingTo("180");
    assertThat(fourth.<List<Integer>>read("$.missedVisits[*].tripNumber")).containsExactly(1, 2, 3);
    // The charge stays in the bill of the count: 4 × 20 + 40 + 40
    shop.delivery().api().post("/delivery/stops/" + pickup(order) + "/count", shop.count(order, 160, 4)).ok();
  }

  @Test
  void aDeliveryManHasHisOwnListAndNobodyOpensAnotherOne() {
    var shop = shop();
    var man = staff(UserRole.delivery_man);
    var other = staff(UserRole.delivery_man);
    UUID area = area(man, true);
    UUID late = bookedIn(area, 2);
    UUID early = bookedIn(area, 1);
    UUID tomorrow = bookedIn(area, 1);
    UUID left = bookedIn(area, 3);
    for (UUID order : List.of(late, early)) {
      db.update("update stops set day = ?::date where id = ?", Shop.day(0), pickup(order));
    }
    yesterday(pickup(left));
    var today = man.api().get("/delivery/stops").ok();
    assertThat(today.<List<String>>read("$.stops[*].orderId")).containsExactly(left.toString(), early.toString(), late.toString());
    assertThat(man.api().get("/delivery/stops?day=" + Shop.day(1)).ok().<List<String>>read("$.stops[*].orderId")).containsExactly(tomorrow.toString());
    assertThat(other.api().get("/delivery/stops").ok().<List<String>>read("$.stops")).isEmpty();

    var path = "/delivery/stops/" + pickup(early);
    for (var stranger : List.of(other, shop.owner())) {
      stranger.api().get(path).refused(404);
      stranger.api().post(path + "/on-my-way", "tap", Shop.tap(0)).refused(404);
      stranger.api().post(path + "/count", shop.count(early, 60, 1)).refused(404);
    }
    // Only one visit is the next one
    man.api().post("/delivery/stops/" + pickup(late) + "/on-my-way", "tap", Shop.tap(1)).ok();
    man.api().post(path + "/on-my-way", "tap", Shop.tap(0)).ok();
    assertThat(man.api().get("/delivery/stops").ok().<List<String>>read("$.stops[*].stop.state")).containsExactly("planned", "on_the_way", "planned");
    assertThat(shop.operations().api().get("/orders/" + late).ok().text("$.status")).isEqualTo("pickup_planned");

    // Given to somebody else at noon
    shop.give(pickup(early), other).ok();
    man.api().post(path + "/arrived", "tap", Shop.tap(0)).refused(404);
    assertThat(other.api().get("/delivery/stops").ok().<List<String>>read("$.stops[*].orderId")).containsExactly(early.toString());
    // What is done stays on the list until the end of the day
    other.api().post(path + "/count", shop.count(early, 60, 1)).ok();
    assertThat(other.api().get("/delivery/stops").ok().<List<String>>read("$.stops[*].stop.state")).containsExactly("done");
    db.update("update stops set finished_at = now() - interval '1 day' where id = ?", pickup(early));
    assertThat(other.api().get("/delivery/stops").ok().<List<String>>read("$.stops")).isEmpty();
    other.api().get(path).refused(404);
  }

  /** He begins with the next visit while the office gives the one before to somebody else. */
  @Test
  void theNextVisitBeginsAlsoWhenTheOneBeforeIsMovedAtTheSameMoment() throws Exception {
    var shop = shop();
    var man = staff(UserRole.delivery_man);
    var other = staff(UserRole.delivery_man);
    UUID before = pickup(shop.book(customer(), shop.item(1, "Shirt", "Iron")));
    UUID next = pickup(shop.book(customer(), shop.item(1, "Shirt", "Iron")));
    shop.give(before, man).ok();
    shop.give(next, man).ok();
    man.api().post("/delivery/stops/" + before + "/on-my-way", "tap", Shop.tap(1)).ok();
    try (var office = db.getDataSource().getConnection(); var sql = office.createStatement()) {
      office.setAutoCommit(false);
      int us = office.unwrap(PGConnection.class).getBackendPID();
      sql.execute("select 1 from orders where id = (select order_id from stops where id = '" + before + "') for update");
      sql.execute("update stops set delivery_man_id = '" + other.id() + "', state = 'planned', on_the_way_at = null where id = '" + before + "'");
      var answer = CompletableFuture.supplyAsync(() -> man.api().post("/delivery/stops/" + next + "/on-my-way", "tap", Shop.tap(0)));
      waitUntil(() -> db.queryForObject("select count(*) from pg_locks where not granted and ? = any(pg_blocking_pids(pid))", Integer.class, us) > 0); // not the locks of other tests
      office.commit();
      assertThat(answer.get().ok().text("$.stop.state")).isEqualTo("on_the_way");
      office.setAutoCommit(true);
    }
    assertThat(db.queryForObject("select delivery_man_id from stops where id = ?", UUID.class, before)).isEqualTo(other.id());
  }

  @Test
  void theShiftLeadTakesTheBagsInWithoutOpeningThem() {
    var shop = shop();
    var customer = customer();
    var man = staff(UserRole.delivery_man);
    UUID order = bookedIn(area(man, true), 1);
    man.api().post("/delivery/stops/" + pickup(order) + "/count", shop.count(order, 60, 1)).ok();
    String bag = shop.operations().api().get("/orders/" + order).ok().text("$.bagNumber");
    assertThat(man.api().get("/delivery/stops").ok().<List<String>>read("$.bags[*].bagNumber")).containsExactly(bag);

    var bags = shop.shiftLead().api().get("/shop/bags").ok();
    assertThat(bags.<List<String>>read("$[?(@.bagNumber=='" + bag + "')].deliveryMan")).containsExactly(man.name());
    assertThat(bags.text()).doesNotContain("House 7", "+88017", "total", "price");
    shop.shiftLead().api().post("/shop/bags/" + bag.toLowerCase() + "/receive").ok();
    shop.shiftLead().api().post("/shop/bags/" + bag + "/receive").refused(404);
    shop.shiftLead().api().post("/shop/bags/999999/receive").refused(404);
    assertThat(shop.operations().api().get("/orders/" + order).ok().text("$.status")).isEqualTo("in_shop");
    assertThat(db.queryForMap("select delivery_man_id, shop_person_id, direction from handovers where order_id = ?", order))
        .containsEntry("delivery_man_id", man.id()).containsEntry("shop_person_id", shop.shiftLead().id()).containsEntry("direction", "into_shop");
    assertThat(man.api().get("/delivery/stops").ok().<List<String>>read("$.bags")).isEmpty();
    assertThat(man.api().get("/notifications").ok().text()).contains("Bag " + bag + " received");
    assertThat(customer.api().get("/orders/search").ok().<Integer>read("$.totalElements")).isZero();
  }

  // ── Small steps ──────────────────────────────────────────────────────────────

  private UUID pickup(UUID order) {
    return shop().pickup(order);
  }

  private UUID bookedIn(UUID area, int window) {
    var shop = shop();
    var customer = customer();
    return shop.tryToBook(customer, null, new Shop.Visits(shop.addressIn(area, customer), Shop.day(1), window, Shop.day(5), 1),
        shop.item(1, "Shirt", "Iron")).ok().id();
  }

  /** The visit was planned for yesterday, 10 to 12. */
  private void yesterday(UUID stop) {
    db.update("update stops set day = ?::date, window_id = 1 where id = ?", Shop.day(-1), stop);
  }

  private void miss(UUID order, String arrived) {
    UUID stop = pickup(order);
    yesterday(stop);
    var man = shop().delivery().api();
    man.post("/delivery/stops/" + stop + "/arrived", "tap", at(arrived)).ok();
    String hour = arrived.substring(0, 3);
    int minute = Integer.parseInt(arrived.substring(3));
    man.post("/delivery/stops/" + stop + "/nobody-home", nobodyHome(hour + "%02d".formatted(minute + 1), hour + "%02d".formatted(minute + 4),
        hour + "%02d".formatted(minute + 6))).ok();
  }

  private static Answer goAgain(Person who, UUID order, int cost) {
    return who.api().patch("/orders/" + order + "/reschedule", "pickup", Api.fields("day", Shop.day(6), "windowId", 1, "cost", cost));
  }

  /** A tap yesterday at this time, which the phone could send only now. */
  private static Map<String, Object> at(String time) {
    return Api.fields("id", UUID.randomUUID(), "doneAt", moment(time), "sentAt", Instant.now());
  }

  private static Map<String, Object> nobodyHome(String firstCall, String secondCall, String done) {
    return Api.fields("tap", at(done), "firstCallAt", firstCall == null ? null : moment(firstCall),
        "secondCallAt", secondCall == null ? null : moment(secondCall), "latitude", 23.75, "longitude", 90.39);
  }

  private static Instant moment(String time) {
    return ShopTime.at(ShopTime.today().minusDays(1), LocalTime.parse(time));
  }

  private static String clock(String moment) {
    return LocalTime.ofInstant(Instant.parse(moment).plusMillis(500), ShopTime.ZONE).truncatedTo(ChronoUnit.MINUTES).toString();
  }

  private static Map<String, Object> changed(Map<String, Object> body, String field, Object value) {
    var next = new LinkedHashMap<>(body);
    next.put(field, value instanceof Number || value instanceof List ? value : value.toString());
    return next;
  }
}
