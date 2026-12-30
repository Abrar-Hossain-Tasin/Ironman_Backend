package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.config.ProductionEnvironmentValidator;
import com.ironman.model.MessageKind;
import com.ironman.model.UserRole;
import com.ironman.service.DeliveryNews;
import com.ironman.service.MessageSender;
import com.ironman.support.Outbox;
import com.ironman.support.Person;
import com.ironman.support.Shop;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.env.MockEnvironment;

/** Messages wait in a list until they are sent, and nobody hears the same thing twice. */
class MessageTest extends ApiTest {
  @Autowired
  private MessageSender sender;
  @Autowired
  private DeliveryNews deliveryNews;

  /** The office always hears it. What nobody else hears comes to the owner in any case. */
  @Test
  void theOwnerChoosesWhichMessagesCome() {
    var shop = shop();
    var customer = customer();
    var owner = shop.owner().api();
    String first = numberOf(shop, shop.book(customer, shop.item(5, "Shirt", "Iron")));
    assertThat(shop.operations().api().get("/notifications").ok().text()).contains("New order " + first);
    assertThat(owner.get("/notifications").ok().text()).doesNotContain(first);
    assertThat(owner.get("/notifications/choices").ok().<List<String>>read("$[?(@.wanted==false)].kind")).containsExactly("booked");

    owner.put("/notifications/choices", "kind", "booked", "wanted", true).ok();
    owner.put("/notifications/choices", "kind", "cancelled", "wanted", false).ok();
    UUID order = shop.book(customer, shop.item(5, "Shirt", "Iron"));
    String second = numberOf(shop, order);
    customer.api().put("/orders/" + order + "/cancel", "reason", "Not needed").ok();
    assertThat(shop.operations().api().get("/notifications").ok().text()).contains("New order " + second, "Cancelled: " + second);
    assertThat(owner.get("/notifications").ok().text()).contains("New order " + second).doesNotContain("Cancelled: " + second);

    owner.put("/notifications/choices", "kind", "decide", "wanted", false).refused(400);
    shop.operations().api().get("/notifications/choices").refused(403);
    shop.operations().api().put("/notifications/choices", "kind", "booked", "wanted", false).refused(403);
  }

  private static String numberOf(Shop shop, UUID order) {
    return shop.operations().api().get("/orders/" + order).ok().text("$.orderNumber");
  }

  @Test
  void everyStepIsToldOnceAndOnOneWay() {
    var shop = shop();
    var customer = customer();
    confirmEmail(customer);
    UUID order = shop.book(customer, shop.item(5, "Shirt", "Iron"));
    Map<String, Object> way = Map.of("tap", Shop.tap(0));
    shop.delivery().api().send("POST", "/delivery/stops/" + shop.pickup(order) + "/on-my-way", way).ok();
    shop.delivery().api().send("POST", "/delivery/stops/" + shop.pickup(order) + "/on-my-way", way).ok(); // the phone sends it again
    shop.delivery().api().post("/delivery/stops/" + shop.pickup(order) + "/count", shop.count(order, 140, 5)).ok();
    shop.receive(order).ok();
    shop.open(order, 5).ok();
    shop.pack(order);
    shop.handOut(order, 140).ok();
    shop.handOver(order, 140, 100, null, null).refused(400); // what is refused is not told either
    shop.handOver(order, 140, 140, null, null).ok();

    waitUntil(() -> count("order_id = ? and state = 'waiting'", order) == 0);
    var all = shop.operations().api().get("/admin/orders/" + order + "/messages").ok();
    assertThat(all.<List<String>>read("$[?(@.person=='" + customer.name() + "')].kind")).containsExactlyInAnyOrder("booked", "on_the_way", "count", "payment");
    assertThat(all.<List<String>>read("$[?(@.person=='" + customer.name() + "' && @.way=='sms')].kind")).containsExactlyInAnyOrder("on_the_way", "count", "payment");
    assertThat(all.<List<String>>read("$[?(@.person=='" + shop.ironer().name() + "')].kind")).containsExactly("ironing");
    assertThat(count("order_id = ? and (state <> 'done' or only_test <> (channel = 'push'))", order)).isZero();
    assertThat(db.queryForObject("select count(*) - count(distinct (user_id, kind, body)) from message_outbox where order_id = ?", Integer.class, order)).isZero();

    // The code for signing up is the first SMS, and it never stands in the list
    var received = outbox.smsTo(customer.phone()).stream().map(Outbox.Sms::text).toList();
    assertThat(received).hasSize(4);
    assertThat(received).anyMatch(text -> text.contains("5 pieces, BDT 140. Counted by " + shop.delivery().name() + ", agreed by Neighbour Mina."));
    assertThat(received).anyMatch(text -> text.contains("BDT 140 paid in cash."));
    assertThat(count("body like '%code is%' or body like '%কোড%'")).isZero();
    assertThat(outbox.waitFor(customer.email(), all.text("$[0].orderNumber")).body()).contains("5 pieces, BDT 140", "Pickup: ", shop.delivery().name());
  }

  /** An e-mail leads to the same message on the website, and that opens the page that fits. Customers get there without signing in. */
  @Test
  void whoTapsOnAMessageGetsToWhatItIsAbout() {
    var shop = shop();
    var customer = customer();
    confirmEmail(customer);
    var office = staff(UserRole.operations_admin);
    UUID order = shop.book(customer, shop.item(5, "Shirt", "Iron"));
    String number = customer.api().get("/orders/" + order).ok().text("$.orderNumber");

    var bell = office.api().get("/notifications").ok();
    Map<String, Object> booked = bell.<List<Map<String, Object>>>read("$[?(@.referenceId=='" + order + "')]").get(0);
    assertThat(booked).containsEntry("kind", "booked").containsEntry("read", false);
    assertThat((String) booked.get("link")).endsWith("/notifications?open=" + booked.get("id"));
    assertThat(outbox.waitFor(office.email(), number).link()).isEqualTo(booked.get("link"));
    assertThat(outbox.waitFor(customer.email(), number).link()).endsWith("/track?order=" + number);

    office.api().put("/notifications/" + booked.get("id") + "/read").ok();
    assertThat(office.api().get("/notifications").ok().<List<Boolean>>read("$[?(@.id=='" + booked.get("id") + "')].read")).containsExactly(true);
    customer.api().put("/notifications/" + booked.get("id") + "/read").refused(404);

    // The tests share the days. As old as the messages that are deleted at night, and the message at the bell can go too
    db.update("delete from notifications where user_id = ?", office.id());
    assertThat(count("user_id = ? and order_id = '" + order + "' and notification_id is null", office.id())).isEqualTo(1);
  }

  /** CU-11: in the app and free of charge. Who deletes the app gets an SMS again. */
  @Test
  void whoHasTheAppGetsItThereAndNoSms() {
    var shop = shop();
    var customer = customer();
    outbox.hasTheApp(customer.id());
    var man = staff(UserRole.delivery_man);
    outbox.hasTheApp(man.id());
    UUID order = shop.book(customer, shop.item(5, "Shirt", "Iron"));
    assertThat(outbox.inTheAppOf(man.id(), order)).isEmpty();
    db.update("update stops set day = ?::date where kind = 'pickup' and order_id = ?", Shop.day(0), order); // today's list is out, so he hears of it
    shop.give(shop.pickup(order), man).ok();
    waitUntil(() -> outbox.inTheAppOf(man.id(), order).size() == 1);
    var ring = outbox.inTheAppOf(man.id(), order).get(0);
    assertThat(ring.kind()).isEqualTo(MessageKind.visits);
    assertThat(man.api().get("/notifications").ok().<List<String>>read("$[?(@.referenceId=='" + order + "')].id")).containsExactly(ring.id().toString());
    man.api().post("/delivery/stops/" + shop.pickup(order) + "/on-my-way", "tap", Shop.tap(0)).ok();
    waitUntil(() -> outbox.inTheAppOf(customer.id(), order).stream().anyMatch(message -> message.title().contains("on the way")));
    assertThat(outbox.smsTo(customer.phone())).hasSize(1); // the code from signing up

    outbox.deletesTheApp(customer.id());
    man.api().post("/delivery/stops/" + shop.pickup(order) + "/count", shop.count(order, 140, 5)).ok();
    waitUntil(() -> outbox.smsTo(customer.phone()).size() == 2);
    assertThat(outbox.smsTo(customer.phone()).get(1).text()).contains("5 pieces, BDT 140");
    assertThat(count("order_id = ? and kind = 'count' and user_id = '" + customer.id() + "' and channel = 'push' and state = 'dropped'", order)).isEqualTo(1);
    assertThat(count("order_id = ? and kind = 'count' and user_id = '" + customer.id() + "' and channel = 'sms' and state = 'done'", order)).isEqualTo(1);
  }

  /** One SMS has room for 160 signs, or 153 if there are more of them. Signs outside the simple alphabet make it much shorter. */
  @Test
  void noSmsIsLongerThanTwo() {
    var shop = shop();
    shop.deliveredOrder(customer());
    waitUntil(() -> count("state = 'waiting' and channel = 'sms' and attempts = 0") == 0);
    assertThat(outbox.allSms().stream().filter(sms -> !sms.text().contains("কোড")).toList()).isNotEmpty().allSatisfy(sms -> {
      boolean isEnglish = StandardCharsets.US_ASCII.newEncoder().canEncode(sms.text());
      if (!isEnglish) {
        assertThat(sms.text()).as("only the copy of an order by phone goes out in Bangla here").contains("অর্ডার IRM");
      }
      assertThat(sms.text().length()).as(sms.text()).isLessThanOrEqualTo(isEnglish ? 306 : 134); // in Bangla there is room for 67 signs in each
    });
  }

  @Test
  void whatDoesNotArriveIsTriedAgainAndThenSomebodyCalls() {
    var shop = shop();
    var customer = customer();
    outbox.breakSms(customer.phone(), true);
    UUID order = shop.inTheShop(customer, shop.item(1, "Shirt", "Iron"));
    var office = shop.operations().api();
    for (int tries = 1; tries <= 5; tries++) {
      int now = tries;
      waitUntil(() -> count("order_id = ? and kind = 'count' and attempts = ? and last_error is not null", order, now) == 1);
      assertThat(count("order_id = ? and kind = 'count' and state = ?", order, now < 5 ? "waiting" : "failed")).isEqualTo(1);
      db.update("update message_outbox set next_try_at = now(), last_error = null where order_id = ? and kind = 'count'", order);
      sender.sendAll();
    }
    outbox.breakSms(customer.phone(), false);
    sender.sendAll();
    assertThat(outbox.smsTo(customer.phone())).hasSize(1); // only the code from signing up
    var toDo = office.get("/admin/messages").ok();
    List<String> ids = toDo.read("$.toDo[?(@.orderId=='" + order + "')].id");
    assertThat(ids).hasSize(1);
    assertThat(toDo.<List<String>>read("$.notLive")).containsExactly("push");
    assertThat(db.queryForList("select kind from order_problems where order_id = ?", String.class, order)).containsExactly("message_not_sent");
    assertThat(office.put("/admin/messages/" + ids.get(0) + "/told").ok().text("$.toldBy")).isEqualTo(shop.operations().name());
    office.put("/admin/messages/" + ids.get(0) + "/told").refused(400);
    assertThat(office.get("/admin/messages").ok().<List<String>>read("$.toDo[?(@.orderId=='" + order + "')].id")).isEmpty();
  }

  @Test
  void onTheWayIsWorthNothingAfterAWhile() {
    var shop = shop();
    var customer = customer();
    // Of his own: on the way to an order of another test, he would tell this customer "not on the way yet"
    var man = staff(UserRole.delivery_man);
    UUID order = shop.book(customer, shop.item(1, "Shirt", "Iron"));
    shop.give(shop.pickup(order), man).ok();
    outbox.breakSms(customer.phone(), true);
    man.api().post("/delivery/stops/" + shop.pickup(order) + "/on-my-way", "tap", Shop.tap(0)).ok();
    waitUntil(() -> count("order_id = ? and kind = 'on_the_way' and last_error is not null", order) == 1);
    outbox.breakSms(customer.phone(), false);
    db.update("update message_outbox set next_try_at = now(), drop_after = now() - interval '1 second' where order_id = ? and kind = 'on_the_way'", order);
    sender.sendAll();
    waitUntil(() -> count("order_id = ? and kind = 'on_the_way' and state = 'dropped'", order) == 1);
    assertThat(outbox.smsTo(customer.phone())).hasSize(1);
  }

  @Test
  void theCustomerHearsTheEveningBeforeWhenTheClothesComeBack() {
    var shop = shop();
    var customer = customer();
    confirmEmail(customer);
    UUID order = shop.packed(customer, shop.item(5, "Shirt", "Iron"));
    var tomorrow = LocalDate.parse(Shop.day(1));
    db.update("update stops set day = ? where order_id = ? and kind = 'delivery'", tomorrow, order);
    deliveryNews.tellReturnsOf(tomorrow);
    var mail = outbox.waitFor(customer.email(), "Your clothes come back");
    assertThat(mail.body()).contains(shop.delivery().name() + " brings them. BDT 140 are due. Please have the exact cash ready, or use bKash.");
    db.update("update notifications set created_at = now() + interval '1 day' where reference_id = ?", order); // as if it was after six
    deliveryNews.tellReturnsOf(tomorrow);
    assertThat(count("order_id = ? and kind = 'return_planned'", order)).isEqualTo(1);
  }

  /** The delivery man calls when he is near. Everything else is on the list of the office. */
  @Test
  void whoWantsCallsIsCalled() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.book(customer, shop.item(1, "Shirt", "Iron"));
    db.update("update stops set contact_way = 'call' where order_id = ?", order);
    shop.delivery().api().post("/delivery/stops/" + shop.pickup(order) + "/on-my-way", "tap", Shop.tap(0)).ok();
    shop.delivery().api().post("/delivery/stops/" + shop.pickup(order) + "/count", shop.count(order, 60, 1)).ok();
    var office = shop.operations().api();
    List<String> calls = office.get("/admin/messages").ok().read("$.toDo[?(@.orderId=='" + order + "' && @.way=='call')].kind");
    assertThat(calls).containsExactly("count");
    assertThat(outbox.smsTo(customer.phone())).hasSize(1);
    assertThat(count("order_id = ? and kind = 'on_the_way'", order)).isZero();
  }

  @Test
  void aCountThatDiffersIsToldToTheCustomerToo() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.inTheShop(customer, shop.item(5, "Shirt", "Iron"));
    shop.open(order, 4).ok();
    waitUntil(() -> smsWith(customer, "At the door we counted 5, in the shop 4. We look for what is missing."));
  }

  /** Otherwise the shop would open, and no customer would ever hear anything. */
  @Test
  void aLiveSystemNeedsRealSenders() {
    var settings = new MockEnvironment().withProperty("STRICT_ENV_VALIDATION", "true").withProperty("app.mail.enabled", "true");
    assertThat(problems(settings)).contains("SMS_ENABLED must be true", "PUSH_ENABLED must be true").doesNotContain("MAIL_ENABLED must be true");
    assertThat(problems(settings.withProperty("app.messages.test-senders", "true"))).doesNotContain("SMS_ENABLED", "PUSH_ENABLED").contains("SERVERS_IN_FRONT");
    assertThat(problems(settings.withProperty("app.auth.servers-in-front", "2"))).doesNotContain("SERVERS_IN_FRONT");
  }

  private static String problems(MockEnvironment settings) {
    try {
      ProductionEnvironmentValidator.validate(settings);
      return "";
    } catch (IllegalStateException ex) {
      return ex.getMessage();
    }
  }

  private boolean smsWith(Person customer, String words) {
    return outbox.smsTo(customer.phone()).stream().anyMatch(sms -> sms.text().contains(words));
  }

  private int count(String where, Object... values) {
    return db.queryForObject("select count(*) from message_outbox where " + where, Integer.class, values);
  }
}
