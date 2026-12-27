package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.model.UserRole;
import com.ironman.support.Api;
import com.ironman.support.Api.Answer;
import com.ironman.support.Person;
import com.ironman.support.Shop;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** A phone had no internet and sends later what was done. Nothing gets lost and nothing counts twice. */
class LateTapTest extends ApiTest {

  /** DE-06: "Three stops are finished without internet. Later each of them arrives once, with the right time." */
  @Test
  void threeStopsWithoutInternetArriveOnceWithTheRightTime() {
    var shop = shop();
    var man = shop.delivery().api();
    var sent = new ArrayList<Runnable>();
    var orders = new ArrayList<UUID>();
    for (int n = 0; n < 3; n++) {
      UUID order = shop.book(customer(), shop.item(2, "Shirt", "Iron"));
      orders.add(order);
      String stop = "/delivery/stops/" + shop.pickup(order);
      int begun = 180 - n * 40;
      var onMyWay = late(begun);
      var arrived = late(begun - 20);
      var count = late(shop.count(order, 80, 2), begun - 30);
      sent.add(() -> man.post(stop + "/on-my-way", "tap", onMyWay).ok());
      sent.add(() -> man.post(stop + "/arrived", "tap", arrived).ok());
      sent.add(() -> assertThat(man.post(stop + "/count", count).ok().text("$.stop.state")).isEqualTo("done"));
    }
    sent.forEach(Runnable::run);
    sent.forEach(Runnable::run); // the answers got lost, so the phone sends everything again

    for (int n = 0; n < 3; n++) {
      var stop = db.queryForMap("select state, on_the_way_at, arrived_at, finished_at from stops where order_id = ? and kind = 'pickup'", orders.get(n));
      assertThat(stop.get("state")).isEqualTo("done");
      assertThat(minutesAgo(stop.get("on_the_way_at"))).isBetween(179L - n * 40, 181L - n * 40);
      assertThat(minutesAgo(stop.get("arrived_at"))).isBetween(159L - n * 40, 161L - n * 40);
      assertThat(minutesAgo(stop.get("finished_at"))).isBetween(149L - n * 40, 151L - n * 40);
      assertThat(count("select count(*) from pieces where order_id = ?", orders.get(n))).isEqualTo(2);
      assertThat(count("select count(*) from counts where order_id = ?", orders.get(n))).isEqualTo(1);
      // "He is on the way" hours later would only confuse. The count still has to be told
      assertThat(count("select count(*) from message_outbox where order_id = ? and kind = 'on_the_way'", orders.get(n))).isZero();
      assertThat(count("select count(*) from message_outbox where order_id = ? and kind = 'count' and channel = 'sms'", orders.get(n))).isEqualTo(1);
    }
    assertThat(waiting(shop, orders.get(0))).isEmpty();
  }

  /** The answer got lost just before midnight. The visit is not on his list any more, but the phone still hears that it is done. */
  @Test
  void aTapThatIsSentAgainAfterMidnightIsDone() {
    var shop = shop();
    UUID order = shop.book(customer(), shop.item(2, "Shirt", "Iron"));
    String stop = "/delivery/stops/" + shop.pickup(order);
    var man = shop.delivery().api();
    var arrived = late(10);
    var count = late(shop.count(order, 80, 2), 5);
    man.post(stop + "/arrived", "tap", arrived).ok();
    man.post(stop + "/count", count).ok();
    db.update("update stops set finished_at = finished_at - interval '1 day' where order_id = ? and kind = 'pickup'", order);

    man.get(stop).refused(404);
    man.post(stop + "/arrived", "tap", arrived).ok();
    assertThat(man.post(stop + "/count", count).ok().text("$.stop.state")).isEqualTo("done");
    assertThat(count("select count(*) from counts where order_id = ?", order)).isEqualTo(1);
  }

  @Test
  void whoWasThereBeforeTheVisitWasMovedKeepsIt() {
    var shop = shop();
    var other = staff(UserRole.delivery_man);
    UUID order = shop.book(customer(), shop.item(2, "Shirt", "Iron"));
    UUID stop = shop.pickup(order);
    shop.give(stop, other).ok();
    var man = shop.delivery().api();
    man.post("/delivery/stops/" + stop + "/arrived", "tap", late(10)).ok();
    man.post("/delivery/stops/" + stop + "/count", late(shop.count(order, 80, 2), 5)).ok();
    assertThat(db.queryForObject("select delivery_man_id from stops where id = ?", UUID.class, stop)).isEqualTo(shop.delivery().id());
    assertThat(shop.operations().api().get("/notifications").ok().text()).contains("The visit is with " + shop.delivery().name() + " again");
    assertThat(shop.seenByOffice(order).text("$.status")).isEqualTo("picked_up");
  }

  @Test
  void aTapAfterTheVisitWasMovedIsKeptForTheOffice() {
    var shop = shop();
    var other = staff(UserRole.delivery_man);
    UUID order = shop.book(customer(), shop.item(2, "Shirt", "Iron"));
    UUID stop = shop.pickup(order);
    shop.give(stop, other).ok();
    db.update("update stops set state = state where id = ?", stop);
    var man = shop.delivery().api();
    var path = "/delivery/stops/" + stop + "/count";
    var body = late(shop.count(order, 80, 2), 0);
    assertThat(man.post(path, body).refused(409).<Boolean>read("$.kept")).isTrue();
    assertThat(man.post(path, body).refused(409).<Boolean>read("$.kept")).isTrue();

    var entry = waiting(shop, order);
    assertThat(entry).hasSize(1);
    assertThat(entry.get(0)).containsEntry("why", "stop_was_moved").containsEntry("wasDone", false).containsEntry("action", "door_count")
        .containsEntry("deliveryMan", shop.delivery().name());
    assertThat(((Map<?, ?>) entry.get(0).get("typed")).get("bagNumber")).isEqualTo(body.get("bagNumber"));
    assertThat(shop.seenByOffice(order).text("$.status")).isEqualTo("pickup_planned");
    assertThat(count("select count(*) from pieces where order_id = ?", order)).isZero();
    assertThat(count("select count(*) from order_problems where order_id = ? and kind = 'stop_was_moved'", order)).isEqualTo(1);

    String settle = "/admin/phones/taps/" + entry.get(0).get("id") + "/settle";
    shop.operations().api().put(settle, "reason", " ").refused(400);
    shop.operations().api().put(settle, "reason", "Both bags were found, the other man collected them").ok();
    shop.operations().api().put(settle, "reason", "Again").refused(400);
    assertThat(waiting(shop, order)).isEmpty();
  }

  /** He has the clothes in his hands. His list names them until the office has looked at it. */
  @Test
  void theBagOfAnOrderThatWasCancelledMeanwhileStaysOnHisList() {
    var shop = shop();
    var nusrat = customer();
    UUID order = shop.book(nusrat, shop.item(2, "Shirt", "Iron"));
    var man = shop.delivery().api();
    nusrat.api().put("/orders/" + order + "/cancel", "reason", "Not needed").ok();
    var body = late(shop.count(order, 80, 2), 5);
    man.post("/delivery/stops/" + shop.pickup(order) + "/count", body).refused(409);
    String mine = "$.bags[?(@.orderId=='" + order + "')]";
    var list = man.get("/delivery/stops").ok();
    assertThat(list.<List<Object>>read(mine + ".bagNumber")).containsExactly(body.get("bagNumber"));
    assertThat(list.<List<Integer>>read(mine + ".pieces")).containsExactly(2);
    assertThat(list.<List<Boolean>>read(mine + ".apart")).containsExactly(true);

    var entry = waiting(shop, order).get(0);
    shop.operations().api().put("/admin/phones/taps/" + entry.get("id") + "/settle", "reason", "Brought back to the customer").ok();
    assertThat(man.get("/delivery/stops").ok().<List<Object>>read(mine)).isEmpty();
  }

  @Test
  void ifTheOtherManHasBegunTheOfficeDecides() {
    var shop = shop();
    var other = staff(UserRole.delivery_man);
    UUID order = shop.book(customer(), shop.item(2, "Shirt", "Iron"));
    UUID stop = shop.pickup(order);
    shop.give(stop, other).ok();
    other.api().post("/delivery/stops/" + stop + "/on-my-way", "tap", Shop.tap(0)).ok();
    assertThat(shop.delivery().api().post("/delivery/stops/" + stop + "/arrived", "tap", late(30)).refused(409).<Boolean>read("$.kept")).isTrue();
    assertThat(waiting(shop, order)).isEmpty(); // nobody has to do anything about "I am here"
    shop.delivery().api().post("/delivery/stops/" + stop + "/count", late(shop.count(order, 80, 2), 20)).refused(409);
    assertThat(waiting(shop, order)).extracting(entry -> entry.get("why")).containsExactly("stop_was_moved");
    assertThat(db.queryForObject("select delivery_man_id from stops where id = ?", UUID.class, stop)).isEqualTo(other.id());
  }

  /** The parcel was never given to him in the system, but he has given it away and has the money. */
  @Test
  void cashIsWrittenDownEvenIfTheStepIsNotPossible() {
    var shop = shop();
    UUID order = shop.packed(customer(), shop.item(1, "Shirt", "Iron"));
    var body = handover(60, 60, 0, null, 15);
    String path = "/delivery/stops/" + shop.wayBack(order) + "/handover";
    shop.delivery().api().post(path, body).refused(409);
    shop.delivery().api().post(path, body).refused(409);
    var cash = db.queryForMap("select amount, cash_holder_id, to_check from payments where order_id = ?", order);
    assertThat(cash.get("amount").toString()).isEqualTo("60.00");
    assertThat(cash.get("cash_holder_id")).isEqualTo(shop.delivery().id());
    assertThat(cash.get("to_check")).isNotNull();
    assertThat(shop.operations().api().get("/notifications").ok().text()).contains("BDT 60 in cash");

    // The accounts admin asks and says that it is right
    var toCheck = shop.accounts().api().get("/payments").ok();
    List<String> ids = toCheck.read("$.toCheck[?(@.orderId=='" + order + "' && @.method=='cash')].id");
    assertThat(ids).hasSize(1);
    assertThat(shop.accounts().api().put("/payments/" + ids.get(0) + "/verify").ok().text("$.state")).isEqualTo("received");
    shop.accounts().api().put("/payments/" + ids.get(0) + "/not-found").refused(400);
  }

  @Test
  void aParcelThatIsGoneStaysDeliveredWhateverWasPaid() {
    var shop = shop();
    // The customer had typed a bKash number meanwhile. His phone did not know it and he took cash
    var customer = customer();
    UUID paidTwice = shop.packed(customer, shop.item(1, "Shirt", "Iron"));
    shop.handOut(paidTwice, 60).ok();
    customer.api().post("/orders/" + paidTwice + "/payments/bkash", "transactionId", "B" + (100_000_000 + System.nanoTime() % 900_000_000)).ok();
    late(shop, paidTwice, handover(60, 60, 0, null, 20)).ok();
    assertThat(shop.seenByOffice(paidTwice).text("$.status")).isEqualTo("delivered");
    assertThat(waiting(shop, paidTwice)).extracting(entry -> entry.get("why")).containsExactly("total_differs");
    assertThat(count("select count(*) from order_problems where order_id = ? and kind = 'money_to_give_back'", paidTwice)).isEqualTo(1);

    // A bKash number that has paid for another order already
    String used = "U" + (100_000_000 + System.nanoTime() % 900_000_000);
    UUID first = shop.packed(customer(), shop.item(1, "Shirt", "Iron"));
    shop.handOut(first, 60).ok();
    shop.handOver(first, 60, 0, 60, used).ok();
    UUID second = shop.packed(customer(), shop.item(1, "Shirt", "Iron"));
    shop.handOut(second, 60).ok();
    late(shop, second, handover(60, 0, 60, used, 20)).ok();
    assertThat(db.queryForObject("select less_paid_reason from stops where order_id = ? and kind = 'delivery'", String.class, second)).contains("bKash");
    assertThat(count("select count(*) from order_problems where order_id = ? and kind = 'delivered_not_paid'", second)).isEqualTo(1);
    assertThat(waiting(shop, second)).hasSize(1);
    assertThat(shop.delivery().api().get("/delivery/stops").ok().<List<String>>read("$..[?(@.orderId=='" + second + "')].lessPaid")).filteredOn(Objects::nonNull).singleElement().asString().contains("bKash");
    // The delivery man thinks that he was paid, so he hears it too
    String number = db.queryForObject("select order_number from orders where id = ?", String.class, second);
    assertThat(shop.delivery().api().get("/notifications").ok().<List<String>>read("$..[?(@.title=='Not paid in full: " + number + "')].body"))
        .singleElement().asString().contains("The bKash number " + used + " was used before. BDT 60 are still due.");
  }

  /** The bag number was in use. He reads why, writes another number on the bag, and the office has nothing left to do. */
  @Test
  void aCountWithABagNumberInUseCanBeSentAgainWithAnotherOne() {
    var shop = shop();
    UUID first = shop.book(customer(), shop.item(1, "Shirt", "Iron"));
    var taken = shop.count(first, 60, 1);
    shop.delivery().api().post("/delivery/stops/" + shop.pickup(first) + "/count", taken).ok();

    UUID order = shop.book(customer(), shop.item(2, "Shirt", "Iron"));
    var path = "/delivery/stops/" + shop.pickup(order) + "/count";
    var body = late(shop.count(order, 80, 2), 30);
    Object free = body.put("bagNumber", taken.get("bagNumber"));
    var refused = shop.delivery().api().post(path, body).refused(409);
    assertThat(refused.<Boolean>read("$.kept")).isTrue();
    assertThat(refused.text("$.detail")).contains("Another order still has this bag number");
    assertThat(refused.text("$.rule")).isEqualTo("bag_number_in_use");
    assertThat(shop.delivery().api().post(path, body).refused(409).text("$.rule")).isEqualTo("bag_number_in_use"); // the same tap again
    assertThat(waiting(shop, order)).hasSize(1);

    var again = late(body, 30);
    again.put("bagNumber", free);
    shop.delivery().api().post(path, again).ok();
    assertThat(shop.seenByOffice(order).text("$.status")).isEqualTo("picked_up");
    assertThat(shop.seenByOffice(order).text("$.bagNumber")).isEqualTo(free);
    assertThat(waiting(shop, order)).isEmpty();
  }

  /** The clothes are with him and the customer has said yes, so the count stands. The bill is still ours. */
  @Test
  void aCountWithAnotherTotalCountsAndTheOfficeCalls() {
    var shop = shop();
    UUID order = shop.book(customer(), shop.item(2, "Shirt", "Iron"));
    var path = "/delivery/stops/" + shop.pickup(order) + "/count";
    shop.delivery().api().post(path, shop.count(order, 75, 2)).refused(400);
    shop.delivery().api().post(path, late(shop.count(order, 75, 2), 30)).ok();
    assertThat(shop.seenByOffice(order).money("$.totalAmount")).isEqualByComparingTo("80");
    assertThat(db.queryForObject("select agreed_total::text from counts where order_id = ?", String.class, order)).isEqualTo("75.00");
    assertThat(waiting(shop, order)).extracting(entry -> entry.get("reason").toString()).allMatch(text -> text.contains("BDT 75") && text.contains("BDT 80"));
  }

  @Test
  void nobodyWritesIntoTheOrderOfAStranger() {
    var shop = shop();
    var stranger = staff(UserRole.delivery_man).api();
    UUID order = shop.packed(customer(), shop.item(1, "Shirt", "Iron"));
    stranger.post("/delivery/stops/" + shop.wayBack(order) + "/handover", handover(60, 60, 0, null, 5)).refused(409);
    assertThat(count("select count(*) from payments where order_id = ?", order)).isZero();
    assertThat(count("select count(*) from client_actions where order_id = ? and not was_done", order)).isZero();
    stranger.post("/delivery/stops/" + UUID.randomUUID() + "/arrived", "tap", late(5)).refused(409);
  }

  @Test
  void theOfficeSeesThePhonesOfTheDeliveryMen() {
    var shop = shop();
    var man = staff(UserRole.delivery_man);
    assertThat(phone(shop, man).get("lastHeardFrom")).isNull();
    var app = visitor().asApp("0.1.0");
    var signIn = app.post("/auth/app/login", "login", man.phone(), "password", PASSWORD).ok();
    app.withToken(signIn.text("$.accessToken")).get("/delivery/stops").ok();
    assertThat(phone(shop, man)).containsEntry("appVersion", "0.1.0").containsEntry("device", "Ironman app, Android");
    assertThat(phone(shop, man).get("lastHeardFrom")).isNotNull();
    List<String> onThePlan = shop.operations().api().get("/admin/stops").ok().read("$.deliveryMen[?(@.id=='" + man.id() + "')].lastHeardFrom");
    assertThat(onThePlan).doesNotContainNull().hasSize(1);
  }

  // ── Small steps ────────────────────────────────────────────────────────────

  /** A tap that the phone has kept for so many minutes. */
  private static Map<String, Object> late(int minutesAgo) {
    var tap = new LinkedHashMap<>(Shop.tap(minutesAgo));
    tap.put("late", true);
    return tap;
  }

  private static Map<String, Object> late(Map<String, Object> body, int minutesAgo) {
    var changed = new LinkedHashMap<>(body);
    changed.put("tap", late(minutesAgo));
    return changed;
  }

  private static Answer late(Shop shop, UUID order, Map<String, Object> body) {
    return shop.delivery().api().post("/delivery/stops/" + shop.wayBack(order) + "/handover", body);
  }

  private static Map<String, Object> handover(int due, int cash, int bkash, String number, int minutesAgo) {
    return Api.fields("tap", late(minutesAgo), "due", due, "cash", cash, "bkash", bkash, "transactionId", number, "receivedBy", "Neighbour Mina");
  }

  private static List<Map<String, Object>> waiting(Shop shop, UUID order) {
    return shop.operations().api().get("/admin/phones").ok().read("$.toCheck[?(@.orderId=='" + order + "')]");
  }

  private static Map<String, Object> phone(Shop shop, Person man) {
    List<Map<String, Object>> found = shop.operations().api().get("/admin/phones").ok().read("$.phones[?(@.personId=='" + man.id() + "')]");
    assertThat(found).hasSize(1);
    return found.get(0);
  }

  private int count(String sql, UUID order) {
    return db.queryForObject(sql, Integer.class, order);
  }

  private static long minutesAgo(Object moment) {
    return ChronoUnit.MINUTES.between(((java.sql.Timestamp) moment).toInstant(), Instant.now().plusSeconds(30));
  }
}
