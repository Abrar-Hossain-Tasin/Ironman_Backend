package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.model.UserRole;
import com.ironman.support.Api;
import com.ironman.support.Api.Answer;
import com.ironman.support.Person;
import com.ironman.support.Shop;
import com.ironman.support.Shop.Visits;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Booking, moving, cancelling, and who goes to the door. */
class BookingTest extends ApiTest {

  @Test
  void fiveShirtsToIronCost140TakaAndTheVisitGoesToTheUsualDeliveryMan() {
    var shop = shop();
    var customer = customer();
    confirmEmail(customer);
    var quote = customer.api().post("/orders/quote", "items", List.of(shop.item(5, "Shirt", "Iron")), "pickupDay", Shop.day(2)).ok();
    assertThat(quote.money("$.servicesTotal")).isEqualByComparingTo("100");
    assertThat(quote.money("$.deliveryCharge")).isEqualByComparingTo("40");
    assertThat(quote.money("$.freeDeliveryFrom")).isEqualByComparingTo("300");
    assertThat(quote.money("$.total")).isEqualByComparingTo("140");
    assertThat(quote.text("$.earliestReturnDay")).isEqualTo(Shop.day(3));

    var order = shop.tryToBook(customer, null, new Visits(shop.address(customer), Shop.day(2), 1, Shop.day(3), 2), shop.item(5, "Shirt", "Iron")).ok();
    assertThat(order.text("$.orderNumber")).matches("IRM-\\d{8}-\\d{4}");
    assertThat(order.money("$.totalAmount")).isEqualByComparingTo("140");
    assertThat(order.text("$.status")).isEqualTo("pickup_planned");
    assertThat(order.text("$.pickup.deliveryMan")).isEqualTo(shop.delivery().name());
    assertThat(order.text("$.pickup.startsAt")).isEqualTo("10:00");
    assertThat(order.text("$.promisedDay")).isEqualTo(Shop.day(3));

    assertThat(plan(Shop.day(2), order.id(), "pickup").deliveryManId()).isEqualTo(shop.delivery().id());
    assertThat(plan(Shop.day(3), order.id(), "delivery").deliveryManId()).isEqualTo(shop.delivery().id());
    assertThat(statuses(customer, order.id())).containsExactly("booked", "pickup_planned");
    assertThat(shop.operations().api().get("/notifications").ok().text()).contains(order.text("$.orderNumber"));
    outbox.waitFor(customer.email(), order.text("$.orderNumber"));
  }

  @Test
  void aSuitAndFourShirtsAreTwoPartsWithTheirFinishAndTheirNotes() {
    var shop = shop();
    var customer = customer();
    var order = shop.tryToBook(customer, null,
        shop.item(1, "Suit (coat and trousers)", "Dry Clean", "hanger", "  Old stain, left sleeve "),
        shop.item(2, "Shirt", "Wash+Iron", "hanger", null),
        shop.item(2, "Shirt", "Wash+Iron", "fold", null)).ok();
    assertThat(order.money("$.totalAmount")).isEqualByComparingTo("600");
    assertThat(order.money("$.deliveryCharge")).isEqualByComparingTo("0");
    assertThat(order.<List<String>>read("$.parts[*].kind")).containsExactlyInAnyOrder("dry_cleaning", "laundry");
    assertThat(order.<List<String>>read("$.items[*].finish")).containsExactly("hanger", "hanger", "fold");
    assertThat(order.text("$.items[0].notes")).isEqualTo("Old stain, left sleeve");
    assertThat(order.<Integer>read("$.serviceDays")).isEqualTo(3);
    assertThat(shop.seenBy(customer, order.id()).<List<String>>read("$.items[*].finish")).containsExactly("hanger", "hanger", "fold");
  }

  @Test
  void nobodyBooksForAPriceThatIsNotTrueAnyMore() {
    var shop = shop();
    var customer = customer();
    UUID home = shop.address(customer);
    var refused = customer.api().post("/orders", "pickupAddressId", home, "deliveryAddressId", home, "pickupDay", Shop.day(1), "pickupWindowId", 1,
        "returnDay", Shop.day(5), "returnWindowId", 2, "items", List.of(shop.item(5, "Shirt", "Iron")), "total", 100).refused(400);
    assertThat(refused.text("$.detail")).contains("BDT 140.");
    assertThat(customer.api().get("/orders/search").ok().<Integer>read("$.totalElements")).isZero();
  }

  /** The order has arrived, its answer has not, and the customer taps again. */
  @Test
  void theSameBookingTwiceIsOneOrder() {
    var shop = shop();
    var customer = customer();
    UUID home = shop.address(customer);
    UUID key = UUID.randomUUID();
    Object[] booking = {"pickupAddressId", home, "deliveryAddressId", home, "pickupDay", Shop.day(1), "pickupWindowId", 1,
        "returnDay", Shop.day(5), "returnWindowId", 2, "items", List.of(shop.item(5, "Shirt", "Iron")), "total", 140, "key", key};
    UUID first = customer.api().post("/orders", booking).ok().id();
    assertThat(customer.api().post("/orders", booking).ok().id()).isEqualTo(first);
    assertThat(customer.api().get("/orders/search").ok().<Integer>read("$.totalElements")).isEqualTo(1);
    // Another customer cannot find an order with it
    var stranger = customer();
    UUID elsewhere = shop.address(stranger);
    var own = stranger.api().post("/orders", "pickupAddressId", elsewhere, "deliveryAddressId", elsewhere, "pickupDay", Shop.day(1), "pickupWindowId", 1,
        "returnDay", Shop.day(5), "returnWindowId", 2, "items", List.of(shop.item(5, "Shirt", "Iron")), "total", 140, "key", key).ok();
    assertThat(own.id()).isNotEqualTo(first);
  }

  @Test
  void aBookingWithAWrongDayTimeOrAddressIsRefused() {
    var shop = shop();
    var customer = customer();
    UUID home = shop.address(customer);
    var shirt = shop.item(1, "Shirt", "Wash");
    shop.tryToBook(customer, null, new Visits(home, Shop.day(1), 1, Shop.day(3), 1), shirt).ok(); // two days for washing
    var tooEarly = shop.tryToBook(customer, null, new Visits(home, Shop.day(1), 1, Shop.day(2), 1), shirt).refused(400);
    assertThat(tooEarly.text("$.detail")).contains("2 days", Shop.day(3));
    shop.tryToBook(customer, null, new Visits(home, Shop.day(-1), 1, Shop.day(3), 1), shirt).refused(400);
    shop.tryToBook(customer, null, new Visits(home, Shop.day(1), 1, Shop.day(31), 1), shirt).refused(400);
    shop.tryToBook(customer, null, new Visits(home, Shop.day(1), 9, Shop.day(3), 1), shirt).refused(400);
    shop.tryToBook(customer, null, new Visits(shop.address(customer()), Shop.day(1), 1, Shop.day(3), 1), shirt).refused(404);
    shop.tryToBook(customer, null, shop.item(1, "Shoe", "Iron")).refused(400);
    shop.tryToBook(customer, null, shop.item(0, "Shirt", "Iron")).refused(400);
    // The shop has stopped coming to this area
    UUID area = area(null, true);
    UUID farAway = shop.addressIn(area, customer);
    db.update("update areas set is_active = false where id = ?", area);
    shop.tryToBook(customer, null, new Visits(farAway, Shop.day(1), 1, Shop.day(3), 1), shirt).refused(400);
  }

  @Test
  void withoutAUsualDeliveryManTheVisitWaitsForTheOffice() {
    var shop = shop();
    var customer = customer();
    UUID home = shop.addressIn(area(null, true), customer);
    var order = shop.tryToBook(customer, null, new Visits(home, Shop.day(3), 1, Shop.day(5), 1), shop.item(1, "Shirt", "Iron")).ok();
    assertThat(order.text("$.status")).isEqualTo("booked");
    assertThat(order.text("$.pickup.deliveryMan")).isNull();
    shop.give(UUID.fromString(order.text("$.pickup.id")), shop.otherDelivery()).ok();
    var given = shop.seenBy(customer, order.id());
    assertThat(given.text("$.status")).isEqualTo("pickup_planned");
    assertThat(given.text("$.pickup.deliveryMan")).isEqualTo(shop.otherDelivery().name());
    assertThat(given.text("$.delivery.deliveryMan")).isNull();
  }

  /** "A stop is moved at noon. A minute later it is on the right list and gone from the wrong one." */
  @Test
  void aVisitThatIsGivenAwayLeavesTheFirstMansListAndBothGetOneMessage() {
    var shop = shop();
    var first = staff(UserRole.delivery_man);
    var second = staff(UserRole.delivery_man);
    UUID area = area(first, true);
    var one = bookedIn(area, customer(), Shop.day(4));
    var two = bookedIn(area, customer(), Shop.day(4));
    // The day has come
    db.update("update stops set day = ?::date where kind = 'pickup' and order_id in (?, ?)", Shop.day(0), one.id(), two.id());
    assertThat(first.api().get("/orders/" + one.id()).ok().text("$.pickup.place.addressLine1")).isEqualTo("House 7, Road 3");
    second.api().get("/orders/" + one.id()).refused(404);

    var admin = shop.operations().api();
    Object[] all = {"stopIds", Stream.of(one, two).flatMap(order -> Stream.of(order.text("$.pickup.id"), order.text("$.delivery.id"))).toList(),
        "deliveryManId", second.id(), "reason", "Fever"};
    admin.put("/admin/stops/delivery-man", all).ok();
    first.api().get("/orders/" + one.id()).refused(404);
    second.api().get("/orders/" + one.id()).ok();
    assertThat(plan(Shop.day(0), two.id(), "pickup").deliveryManId()).isEqualTo(second.id());
    // Nobody has seen the list of the return day yet, so there is no message about it
    assertThat(titles(first)).containsExactly("2 visits are not yours any more");
    assertThat(titles(second)).containsExactly("2 new visits for you");
    assertThat(first.api().get("/notifications").ok().text()).doesNotContain("House 7");

    admin.put("/admin/stops/delivery-man", all).refused(400); // he has them already
    assertThat(titles(second)).hasSize(1);
    var history = db.queryForMap("select * from change_log where subject = 'stop' and subject_id = ?", one.text("$.pickup.id"));
    assertThat(history).containsEntry("order_id", one.id()).containsEntry("old_value", first.name()).containsEntry("new_value", second.name())
        .containsEntry("reason", "Fever").containsEntry("changed_by", shop.operations().id());
  }

  @Test
  void onlyADeliveryManWithAnOpenAccountGetsAVisit() {
    var shop = shop();
    var order = bookedIn(shop.area(), customer(), Shop.day(4));
    UUID pickup = UUID.fromString(order.text("$.pickup.id"));
    shop.give(pickup, shop.ironer()).refused(400);
    var gone = staff(UserRole.delivery_man);
    db.update("update users set is_active = false where id = ?", gone.id());
    shop.give(pickup, gone).refused(400);
    shop.give(UUID.randomUUID(), shop.delivery()).refused(404);
    shop.operations().api().put("/admin/stops/delivery-man", "stopIds", List.of(pickup.toString()), "deliveryManId", shop.otherDelivery().id(),
        "reason", " ").refused(400);
    db.update("update areas set usual_delivery_man_id = ? where id = ?", shop.delivery().id(), shop.area());
    assertThat(shop.operations().api().get("/admin/stops").ok().<List<String>>read("$.deliveryMen[*].id"))
        .contains(shop.delivery().id().toString()).doesNotContain(gone.id().toString(), shop.ironer().id().toString());
  }

  @Test
  void aVisitIsMovedOnlyToALaterTimeWithRoom() {
    var shop = shop();
    var customer = customer();
    var mans = staff(UserRole.delivery_man);
    UUID home = shop.addressIn(area(mans, true), customer);
    UUID order = shop.tryToBook(customer, null, new Visits(home, Shop.day(6), 2, Shop.day(8), 2), shop.item(1, "Shirt", "Wash")).ok().id();

    move(customer, order, "pickup", Shop.day(6), 2).refused(400); // it is there already
    move(customer, order, "pickup", Shop.day(6), 1).refused(400); // earlier
    move(customer, order, "pickup", Shop.day(5), 3).refused(400);
    move(customer, order, "pickup", Shop.day(7), 1).refused(400); // then the return day would be too early
    move(customer, order, "delivery", Shop.day(31), 1).refused(400);
    customer.api().patch("/orders/" + order + "/reschedule", "reason", "Nothing chosen").refused(400);
    assertThat(shop.seenBy(customer, order).text("$.pickup.day")).isEqualTo(Shop.day(6));

    shop.give(UUID.fromString(shop.seenBy(customer, order).text("$.pickup.id")), shop.otherDelivery()).ok();
    var sameDay = move(customer, order, "pickup", Shop.day(6), 4).ok();
    assertThat(sameDay.text("$.pickup.startsAt")).isEqualTo("18:00");
    assertThat(sameDay.text("$.pickup.deliveryMan")).isEqualTo(shop.otherDelivery().name()); // he comes later that day
    var bothLater = customer.api().patch("/orders/" + order + "/reschedule", "pickup", Api.fields("day", Shop.day(9), "windowId", 1),
        "delivery", Api.fields("day", Shop.day(12), "windowId", 3), "reason", "Not in town").ok();
    assertThat(bothLater.text("$.pickup.deliveryMan")).isEqualTo(mans.name()); // another day, the usual man again
    assertThat(bothLater.text("$.promisedDay")).isEqualTo(Shop.day(12));
    assertThat(db.queryForList("select reason from change_log where order_id = ? and what = 'time' order by id", String.class, order))
        .containsExactly("Moved by the customer", "Not in town", "Not in town");

    move(customer(), order, "pickup", Shop.day(10), 1).refused(404);
    move(shop.accounts(), order, "pickup", Shop.day(10), 1).refused(403);
    move(shop.operations(), order, "pickup", Shop.day(10), 1).ok();
    assertThat(titles(customer)).contains("New time for " + bothLater.text("$.orderNumber"));
  }

  @Test
  void anotherAddressBringsTheManOfThatArea() {
    var shop = shop();
    var customer = customer();
    var there = staff(UserRole.delivery_man);
    UUID order = shop.book(customer, shop.item(1, "Shirt", "Iron"));
    UUID office = shop.addressIn(area(there, true), customer);
    var moved = customer.api().patch("/orders/" + order + "/reschedule", "delivery", Api.fields("addressId", office)).ok();
    assertThat(moved.text("$.delivery.deliveryMan")).isEqualTo(there.name());
    assertThat(moved.text("$.pickup.deliveryMan")).isEqualTo(shop.delivery().name());
    UUID strangers = shop.address(customer());
    customer.api().patch("/orders/" + order + "/reschedule", "delivery", Api.fields("addressId", strangers)).refused(404);
  }

  @Test
  void onceTheDeliveryManIsOnTheWayThePickupIsNotMovedButStillCancelled() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.book(customer, shop.item(1, "Shirt", "Iron"));
    db.update("update stops set state = 'on_the_way', on_the_way_at = now() where order_id = ? and kind = 'pickup'", order);
    db.update("update orders set status = 'on_the_way_to_pickup' where id = ?", order);
    assertThat(shop.seenBy(customer, order).<Boolean>read("$.canMovePickup")).isFalse();
    move(customer, order, "pickup", Shop.day(15), 1).refused(400);
    assertThat(shop.seenBy(customer, order).<Boolean>read("$.canCancel")).isTrue();
    customer.api().put("/orders/" + order + "/cancel", "reason", "Changed my mind").ok();
    var cancelled = shop.seenBy(customer, order);
    assertThat(cancelled.text("$.status")).isEqualTo("cancelled");
    assertThat(cancelled.text("$.cancelReason")).isEqualTo("Changed my mind");
    assertThat(cancelled.<Boolean>read("$.canCancel")).isFalse();
    customer.api().put("/orders/" + order + "/cancel").refused(400);
  }

  @Test
  void aCancelledOrderGivesItsPlaceAndItsCouponBack() {
    var shop = shop();
    shop.owner().api().post("/admin/coupons", "code", "LASTONE", "discountType", "fixed", "discountValue", 10, "minOrderAmount", 0,
        "maxUses", 1, "maxUsesPerUser", 1, "active", true).ok();
    var customer = customer();
    var visits = new Visits(shop.address(customer), Shop.day(17), 5, Shop.day(20), 1);
    var shirt = shop.item(1, "Shirt", "Iron");
    UUID order = shop.tryToBook(customer, "LASTONE", visits, shirt).ok().id();
    long left = placesLeft(Shop.day(17), 5);
    assertThat(customer.api().get("/coupons/used").ok().<List<String>>read("$")).containsExactly("LASTONE"); // so its offer is not shown to them
    shop.tryToBook(customer(), "LASTONE", shirt).refused(400);
    customer.api().put("/orders/" + order + "/cancel").ok();
    assertThat(customer.api().get("/coupons/used").ok().<List<String>>read("$")).isEmpty();
    assertThat(placesLeft(Shop.day(17), 5)).isEqualTo(left + 1);
    assertThat(shop.operations().api().get("/admin/stops?day=" + Shop.day(17)).ok().text()).doesNotContain(order.toString());
    assertThat(shop.tryToBook(customer, "LASTONE", visits, shirt).ok().money("$.discountAmount")).isEqualByComparingTo("10");
  }

  /** The price is shown with it, so the booking has to take it too. */
  @Test
  void aCouponTypedWithBanglaDigitsIsTakenAtTheBooking() {
    var shop = shop();
    shop.owner().api().post("/admin/coupons", "code", "BANGLA10", "discountType", "fixed", "discountValue", 10, "minOrderAmount", 0,
        "maxUses", 5, "maxUsesPerUser", 1, "active", true).ok();
    var customer = customer();
    var booked = shop.tryToBook(customer, " bangla১০ ", shop.item(1, "Shirt", "Iron")).ok();
    assertThat(booked.money("$.discountAmount")).isEqualByComparingTo("10");
    assertThat(booked.text("$.couponCode")).isEqualTo("BANGLA10");
    shop.tryToBook(customer, "BANGLA১০", shop.item(1, "Shirt", "Iron")).refused(400); // the same coupon, so it is used once
  }

  @Test
  void onAFullTimeADayOffOrAFullDayNobodyCanBook() {
    var shop = shop();
    var customer = customer();
    UUID home = shop.address(customer);
    var shirt = shop.item(1, "Shirt", "Iron");
    for (int place = 0; place < 3; place++) {
      shop.tryToBook(customer, null, new Visits(home, Shop.day(22), 5, Shop.day(24), 1), shirt).ok();
    }
    assertThat(placesLeft(Shop.day(22), 5)).isZero();
    var full = shop.tryToBook(customer, null, new Visits(home, Shop.day(22), 5, Shop.day(24), 1), shirt).refused(409);
    assertThat(full.text("$.detail")).isEqualTo("This time is full. Please choose another one.");
    assertThat(full.text("$.rule")).isEqualTo("window_is_full");

    db.update("insert into shop_days (day, piece_limit, is_open, closed_note) values (?::date, 5, true, null), (?::date, 5, false, 'Eid')",
        Shop.day(26), Shop.day(27));
    shop.tryToBook(customer, null, new Visits(home, Shop.day(23), 1, Shop.day(26), 1), shop.item(4, "Shirt", "Iron")).ok();
    var tooMuch = shop.tryToBook(customer, null, new Visits(home, Shop.day(23), 1, Shop.day(26), 1), shop.item(2, "Shirt", "Iron")).refused(409);
    assertThat(tooMuch.text("$.detail")).startsWith("Too many pieces");
    shop.tryToBook(customer, null, new Visits(home, Shop.day(23), 1, Shop.day(26), 1), shirt).ok();
    var closed = shop.tryToBook(customer, null, new Visits(home, Shop.day(23), 1, Shop.day(27), 1), shirt).refused(409);
    assertThat(closed.text("$.detail")).startsWith("The shop is closed");

    var days = visitor().get("/services/slots?from=" + Shop.day(26) + "&days=2").ok();
    assertThat(days.<List<Integer>>read("$[*].piecesLeft")).containsExactly(0, 5);
    assertThat(days.<List<Boolean>>read("$[*].open")).containsExactly(true, false);
    assertThat(days.text("$[1].note")).isEqualTo("Eid");
    assertThat(days.<Integer>read("$[1].windows.length()")).isZero();
  }

  /** Until now only one of them was saved. */
  @Test
  void bookingsAtTheSameMomentAreAllSaved() {
    var shop = shop();
    var customers = IntStream.range(0, 8).mapToObj(i -> customer()).toList();
    var homes = customers.stream().map(shop::address).toList();
    var answers = IntStream.range(0, 8).parallel().mapToObj(i -> shop.tryToBook(customers.get(i), null,
        new Visits(homes.get(i), Shop.day(1 + i % 2), 1, Shop.day(4 - i % 2), 2), shop.item(1, "Shirt", "Iron"))).toList();
    assertThat(answers).allSatisfy(Answer::ok);
    assertThat(answers.stream().map(answer -> answer.text("$.orderNumber")).distinct()).hasSize(8);
  }

  /** Eight people want the last three places. */
  @Test
  void theLastPlacesAreGivenOnlyOnce() {
    var shop = shop();
    var customers = IntStream.range(0, 8).mapToObj(i -> customer()).toList();
    var homes = customers.stream().map(shop::address).toList();
    var states = IntStream.range(0, 8).parallel().mapToObj(i -> shop.tryToBook(customers.get(i), null,
        new Visits(homes.get(i), Shop.day(18), 5, Shop.day(21), 2), shop.item(1, "Shirt", "Iron")).status()).toList();
    assertThat(states).containsOnly(200, 409);
    assertThat(states.stream().filter(state -> state == 200)).hasSize(3);
    assertThat(placesLeft(Shop.day(18), 5)).isZero();
  }

  @Test
  void theDaysAreShownWithTheirTimesAndTheRoomThatIsLeft() {
    var days = visitor().get("/services/slots").ok();
    assertThat(days.<List<String>>read("$[*].day")).hasSize(14).startsWith(Shop.day(0)).endsWith(Shop.day(13));
    assertThat(days.<List<String>>read("$[1].windows[*].startsAt")).containsExactly("10:00", "14:00", "16:00", "18:00", "20:00");
    assertThat(days.<List<String>>read("$[1].windows[*].endsAt")).containsExactly("12:00", "16:00", "18:00", "20:00", "22:00");
    assertThat(visitor().get("/services/slots?from=" + Shop.day(-9) + "&days=1").ok().<List<String>>read("$[*].day")).containsExactly(Shop.day(0));
    assertThat(visitor().get("/services/slots?from=" + Shop.day(29) + "&days=100").ok().<Integer>read("$.length()")).isEqualTo(2);
    assertThat(visitor().get("/services/slots?from=" + LocalDate.now().plusYears(3)).ok().<Integer>read("$.length()")).isZero();
    visitor().get("/services/slots?from=tomorrow").refused(400);
  }

  @Test
  void theOfficeWritesNotesThatTheCustomerDoesNotSee() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.book(customer, shop.item(1, "Shirt", "Iron"));
    String notes = "/admin/orders/" + order + "/notes";
    shop.operations().api().post(notes, "body", "  Has called twice ").ok();
    shop.operations().api().post(notes, "body", " ").refused(400);
    shop.accounts().api().post(notes, "body", "x").refused(403);
    var seen = shop.accounts().api().get(notes).ok();
    assertThat(seen.<List<String>>read("$[*].body")).containsExactly("Has called twice");
    assertThat(seen.text("$[0].writtenBy")).isEqualTo(shop.operations().name());
    customer.api().get(notes).refused(403);
    // The next shift sees it without opening the order
    var fresh = shop.accounts().api().get("/admin/orders/notes").ok();
    assertThat(fresh.<List<String>>read("$[?(@.orderId == '" + order + "')].body")).containsExactly("Has called twice");
    customer.api().get("/admin/orders/notes").refused(403);
    assertThat(shop.seenBy(customer, order).text()).doesNotContain("Has called twice");
  }

  @Test
  void visitsThatNobodyFinishedAreShownUntilSomebodyDoes() {
    var shop = shop();
    var order = bookedIn(shop.area(), customer(), Shop.day(4));
    db.update("update stops set day = ?::date where order_id = ? and kind = 'pickup'", Shop.day(-1), order.id());
    var today = shop.operations().api().get("/admin/stops").ok();
    assertThat(today.<List<String>>read("$.leftOver[*].orderId")).contains(order.id().toString());
    assertThat(today.<List<String>>read("$.stops[*].orderId")).doesNotContain(order.id().toString());
  }

  /** The regular man is switched off, or the area has none. When its time is over, it stands in the list as a late one instead. */
  @Test
  void aVisitOfTodayThatNobodyHasIsAProblem() {
    var shop = shop();
    var order = bookedIn(area(null, true), customer(), Shop.day(4)).id();
    assertThat(problems(order)).isEmpty(); // there is still time
    int last = db.queryForObject("select id from time_windows order by ends_at desc limit 1", Integer.class);
    db.update("update stops set day = ?::date, window_id = ? where order_id = ? and kind = 'pickup'", Shop.day(0), last, order);
    boolean over = Boolean.TRUE.equals(db.queryForObject("select (now() at time zone 'Asia/Dhaka')::time > ends_at from time_windows where id = ?", Boolean.class, last));
    assertThat(problems(order)).containsExactly(over ? "late" : "nobody_has_it");
    shop.give(db.queryForObject("select id from stops where order_id = ? and kind = 'pickup'", UUID.class, order), shop.delivery()).ok();
    assertThat(problems(order)).doesNotContain("nobody_has_it");
  }

  private List<String> problems(UUID order) {
    return shop().operations().api().get("/admin/problems").ok().read("$[?(@.orderId == '" + order + "')].kind");
  }

  private Answer bookedIn(UUID area, Person customer, String pickupDay) {
    var shop = shop();
    String returnDay = LocalDate.parse(pickupDay).plusDays(3).toString();
    return shop.tryToBook(customer, null, new Visits(shop.addressIn(area, customer), pickupDay, 3, returnDay, 3), shop.item(1, "Shirt", "Iron")).ok();
  }

  private static Answer move(Person who, UUID order, String visit, String day, int window) {
    return who.api().patch("/orders/" + order + "/reschedule", visit, Api.fields("day", day, "windowId", window));
  }

  private record Planned(UUID deliveryManId) {}

  private Planned plan(String day, UUID order, String kind) {
    List<String> men = shop().operations().api().get("/admin/stops?day=" + day).ok()
        .read("$.stops[?(@.orderId=='" + order + "' && @.stop.kind=='" + kind + "')].stop.deliveryManId");
    assertThat(men).hasSize(1);
    return new Planned(UUID.fromString(men.get(0)));
  }

  private long placesLeft(String day, int window) {
    List<Integer> left = visitor().get("/services/slots?from=" + day + "&days=1").ok().read("$[0].windows[?(@.id==" + window + ")].left");
    return left.get(0);
  }

  private static List<String> statuses(Person customer, UUID order) {
    return customer.api().get("/orders/" + order + "/tracking").ok().read("$[*].status");
  }

  private static List<String> titles(Person person) {
    return person.api().get("/notifications").ok().read("$[*].title");
  }
}
