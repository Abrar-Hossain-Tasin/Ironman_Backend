package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.model.UserRole;
import com.ironman.support.Api;
import com.ironman.support.Api.Answer;
import com.ironman.support.Person;
import com.ironman.support.Shop;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;

/** Every taka: envelopes, differences, closed days, money that goes out, and money that goes back to customers. */
class CashTest extends ApiTest {

  // ── From the door to the closed day ──────────────────────────────────────────

  /** DE-05: change, two orders, the envelope, and a receipt with the name of the person who counted. */
  @Test
  void aShiftFromTheChangeToTheReceipt() {
    var shop = shop();
    var arif = staff(UserRole.delivery_man);
    var rashed = shop.accounts().api();
    fill(shop, 2000);
    rashed.post("/admin/cash/change", "personId", arif.id(), "amount", 500).ok();
    UUID first = paidInCash(shop, arif, 5, 140);
    paidInCash(shop, arif, 1, 60);

    var mine = arif.api().get("/delivery/cash").ok();
    assertThat(mine.money("$.expected")).isEqualByComparingTo("700");
    assertThat(mine.money("$.change")).isEqualByComparingTo("500");
    assertThat(mine.<List<Object>>read("$.lines")).hasSize(2);
    assertThat(cashIsWith(shop, first)).isEqualTo("with " + arif.name());
    assertThat(shop.otherDelivery().api().get("/delivery/cash").ok().text()).doesNotContain(first.toString());

    arif.api().post("/delivery/cash/envelopes", envelope(640, 640)).refused(400); // the list says 700
    var closed = arif.api().post("/delivery/cash/envelopes", envelope(700, 700)).ok();
    assertThat(closed.money("$.expected")).isEqualByComparingTo("0");
    arif.api().post("/delivery/cash/envelopes", envelope(700, 700)).refused(400); // a second tap
    assertThat(cashIsWith(shop, first)).isEqualTo("in the envelope of " + arif.name());

    String envelope = closed.text("$.envelopes[0].id");
    assertThat(rashed.get("/admin/cash/envelopes/" + envelope + "/payments").ok().<List<Object>>read("$")).hasSize(2);
    arif.api().put("/admin/cash/envelopes/" + envelope + "/count", "amount", 700).refused(403);
    rashed.put("/admin/cash/envelopes/" + envelope + "/count", "amount", 700).ok();
    rashed.put("/admin/cash/envelopes/" + envelope + "/count", "amount", 700).ok(); // a second tap
    rashed.put("/admin/cash/envelopes/" + envelope + "/count", "amount", 600).refused(400);
    var receipt = arif.api().get("/delivery/cash").ok();
    assertThat(receipt.text("$.envelopes[0].countedBy")).isEqualTo(shop.accounts().name());
    assertThat(receipt.money("$.envelopes[0].difference")).isEqualByComparingTo("0");
    assertThat(arif.api().get("/notifications").ok().text()).contains("BDT 700 counted", "That is right.");
    assertThat(cashIsWith(shop, first)).isEqualTo("in the shop, counted by " + shop.accounts().name());
  }

  /** AD-09: 6,050 instead of 6,400 taka is red, and the day closes only with an explanation. */
  @Test
  void aDayClosesOnlyWhenEverythingIsCountedAndExplained() {
    var shop = shop();
    var arif = staff(UserRole.delivery_man);
    var rashed = shop.accounts().api();
    String day = Shop.day(-40);
    UUID order = shop.book(customer(), shop.item(5, "Shirt", "Iron"));
    cashOn(day, order, arif, 6400);
    String number = "B" + (100_000_000 + System.nanoTime() % 900_000_000);
    db.update("""
        insert into payments (order_id, method, amount, paid_by_name, collected_by, payment_reference, collected_at, business_day)
        values (?, 'bkash', 100, 'Mina', ?, ?, now(), ?::date)""", order, arif.id(), number, day);

    var close = "/admin/cash/days/" + day + "/close";
    assertThat(rashed.put(close, "note", "").refused(409).text("$.rule")).isEqualTo("closing_needs_envelopes");
    db.update("insert into cash_envelopes (delivery_man_id, business_day, expected_amount, amount, handed_to, closed_at) values (?, ?::date, 6400, 6400, 'box', now())", arif.id(), day);
    db.update("update payments set envelope_id = (select id from cash_envelopes where delivery_man_id = ?) where cash_holder_id = ?", arif.id(), arif.id());
    assertThat(rashed.put(close, "note", "").refused(409).text("$.rule")).isEqualTo("closing_needs_counts");

    String envelope = db.queryForObject("select id from cash_envelopes where delivery_man_id = ?", String.class, arif.id());
    var counted = rashed.put("/admin/cash/envelopes/" + envelope + "/count", "amount", 6050).ok();
    String here = "$.days[?(@.day=='" + day + "')]";
    assertThat(counted.<List<Boolean>>read(here + ".envelopes[0].red")).containsExactly(true);
    assertThat(counted.<List<Number>>read(here + ".envelopes[0].difference").get(0).intValue()).isEqualTo(-350);
    assertThat(counted.<List<String>>read(here + ".stillOpen[*]")).containsExactly("The difference of " + arif.name() + " has no explanation.", "1 bKash number is not checked.");
    assertThat(shop.owner().api().get("/notifications").ok().text()).contains("Another amount: envelope of " + arif.name());
    assertThat(rashed.put(close, "note", "").refused(409).text("$.rule")).isEqualTo("closing_needs_explanations");

    rashed.put("/admin/cash/envelopes/" + envelope + "/explain", "reason", " ").refused(400);
    assertThat(rashed.put("/admin/cash/envelopes/" + envelope + "/explain", "reason", ".").refused(400).text("$.detail")).contains("why");
    assertThat(shop.operations().api().get("/admin/problems").ok().<List<Number>>read("$[?(@.kind=='cash_difference' && @.person=='" + arif.name() + "')].amount").get(0).intValue()).isEqualTo(-350);
    rashed.put("/admin/cash/envelopes/" + envelope + "/explain", "reason", "A customer got 350 too much change back").ok();
    rashed.put("/admin/cash/envelopes/" + envelope + "/explain", "reason", "Something else").refused(400);
    assertThat(rashed.put(close, "note", "").refused(409).text("$.rule")).isEqualTo("closing_needs_bkash_checks");
    List<String> ids = rashed.get("/payments").ok().read("$.toCheck[?(@.transactionId=='" + number + "')].id");
    rashed.put("/payments/" + ids.get(0) + "/verify").ok();
    shop.operations().api().put(close, "note", "").refused(403);
    assertThat(rashed.put(close, "note", "Fine").ok().<List<Object>>read(here)).isEmpty();
    rashed.put(close, "note", "Again").ok(); // changes nothing
    assertThat(db.queryForObject("select closing_note from shop_days where day = ?::date", String.class, day)).isEqualTo("Fine");
    assertThat(shop.owner().api().get("/admin/money?day=" + day).ok().<Boolean>read("$.closed")).isTrue();

    // From now on nothing of this day changes, not even around the backend
    assertThat(refusedBy("insert into payments (order_id, method, amount, paid_by_name, collected_by, collected_at, business_day) values (?, 'cash', 5, 'x', ?, now(), ?::date)",
        order, arif.id(), day)).contains("closed");
    assertThat(refusedBy("update shop_days set books_closed_at = null, books_closed_by = null where day = ?::date", day)).contains("closed");
    assertThat(rashed.put("/admin/cash/days/" + Shop.day(0) + "/close", "note", "").refused(409).text("$.rule")).isEqualTo("day_is_not_over");
  }

  /** The 350 taka stay on the name until the owner decides. The next envelope is right without them. */
  @Test
  void whatIsMissingIsRedOnceAndOnlyTheOwnerTakesItOffTheName() {
    var shop = shop();
    var arif = staff(UserRole.delivery_man);
    var rashed = shop.accounts().api();
    paidInCash(shop, arif, 5, 140);
    count(shop, handIn(arif, 140, 100), 100);
    paidInCash(shop, arif, 1, 60);
    var mine = arif.api().get("/delivery/cash").ok();
    assertThat(mine.money("$.expected")).isEqualByComparingTo("100");
    assertThat(mine.money("$.before")).isEqualByComparingTo("40");

    String second = handIn(arif, 100, 60);
    count(shop, second, 60);
    assertThat(arif.api().get("/delivery/cash").ok().<List<Boolean>>read("$.envelopes[?(@.id=='" + second + "')].red")).containsExactly(false); // nothing new is missing
    var takeOff = "/admin/cash/men/" + arif.id() + "/take-off";
    rashed.post(takeOff, "reason", "I believe him").refused(403);
    // It waits for the owner, so it stands under "To decide" until then
    var waiting = "$.cash[?(@.id=='" + arif.id() + "')].before";
    assertThat(shop.owner().api().get("/admin/decisions").ok().<List<Number>>read(waiting).get(0).intValue()).isEqualTo(40);
    shop.owner().api().post(takeOff, "reason", "Nobody can find it").ok();
    assertThat(shop.owner().api().get("/admin/decisions").ok().<List<Number>>read(waiting)).isEmpty();
    shop.owner().api().post(takeOff, "reason", "Nobody can find it").refused(400);
    assertThat(arif.api().get("/delivery/cash").ok().money("$.expected")).isEqualByComparingTo("0");
    assertThat(db.queryForObject("select amount from expenses where kind = 'shortage' and cash_holder_id = ?", BigDecimal.class, arif.id())).isEqualByComparingTo("40");

    // His own words stand beside the count, and nobody else can write them
    var words = "/delivery/cash/envelopes/" + second + "/answer";
    staff(UserRole.delivery_man).api().put(words, "reason", "Not my envelope").refused(404);
    arif.api().put(words, "reason", "I put everything into it").ok();
    arif.api().put(words, "reason", "Something else").refused(400);
    assertThat(shop.owner().api().get("/notifications").ok().text()).contains(arif.name() + " about the envelope of", "I put everything into it");

    // Too much in the envelope is a difference too
    paidInCash(shop, arif, 1, 60);
    count(shop, handIn(arif, 60, 65), 65);
    assertThat(arif.api().get("/delivery/cash").ok().money("$.expected")).isEqualByComparingTo("-5");
    shop.owner().api().post(takeOff, "reason", "A customer gave too much").ok();
    assertThat(arif.api().get("/delivery/cash").ok().money("$.expected")).isEqualByComparingTo("0");
    // It came from nowhere, and not from the owner
    assertThat(db.queryForObject("select from_place from money_transfers where person_id = ? order by made_at desc limit 1", String.class, arif.id())).isEqualTo("surplus");
  }

  /** 999999 instead of 180. Put right once, both numbers stay, and nothing can be built on the wrong one before. */
  @Test
  void aCountThatWasTypedWrongIsPutRightOnce() {
    var shop = shop();
    var arif = staff(UserRole.delivery_man);
    var rashed = shop.accounts().api();
    paidInCash(shop, arif, 5, 140);
    String envelope = handIn(arif, 140, 140);
    String recount = "/admin/cash/envelopes/" + envelope + "/recount";
    rashed.put(recount, "amount", 140, "reason", "Not counted yet").refused(400);
    count(shop, envelope, 999_999);
    arif.api().put(recount, "amount", 140, "reason", "Me").refused(403);
    rashed.put(recount, "amount", 140, "reason", " ").refused(400);
    rashed.put(recount, "amount", 999_999, "reason", "The same").refused(400);
    rashed.put(recount, "amount", 140, "reason", "Typed a wrong number").ok();
    rashed.put(recount, "amount", 150, "reason", "Once more").refused(400);

    var mine = arif.api().get("/delivery/cash").ok();
    assertThat(mine.money("$.expected")).isEqualByComparingTo("0");
    assertThat(mine.<List<Number>>read("$.envelopes[?(@.id=='" + envelope + "')].corrected.first").get(0).intValue()).isEqualTo(999_999);
    assertThat(mine.<List<Boolean>>read("$.envelopes[?(@.id=='" + envelope + "')].red")).containsExactly(false);
    assertThat(shop.owner().api().get("/notifications").ok().text()).contains("Count corrected: envelope of " + arif.name());
    assertThat(refusedBy("update cash_envelopes set counted_amount = 1 where id = ?::uuid", envelope)).contains("only once");

    // After the next envelope the first one stays as it is
    paidInCash(shop, arif, 1, 60);
    String second = handIn(arif, 60, 60);
    count(shop, second, 50);
    paidInCash(shop, arif, 1, 60);
    handIn(arif, 70, 70);
    rashed.put("/admin/cash/envelopes/" + second + "/recount", "amount", 60, "reason", "Too late").refused(400);
  }

  /** Arif hands in the envelope while a step still waits on the phone. The money was in it, and the count is right in the end. */
  @Test
  void cashThatAPhoneReportsLaterBelongsToItsEnvelope() {
    var shop = shop();
    var arif = staff(UserRole.delivery_man);
    paidInCash(shop, arif, 1, 60);
    UUID waits = onTheWayTo(shop, arif, 5, 140);
    Instant before = Instant.now();
    var body = Api.fields("expected", 60, "amount", 200, "handedTo", "accounts", "waiting", 1);
    String envelope = arif.api().post("/delivery/cash/envelopes", body).ok().text("$.envelopes[0].id");
    assertThat(shop.accounts().api().get("/notifications").ok().text()).contains("Envelope of " + arif.name(), "1 step still waits on the phone");
    count(shop, envelope, 200);
    assertThat(arif.api().get("/delivery/cash").ok().<Boolean>read("$.envelopes[0].red")).isTrue();

    var tap = Api.fields("id", UUID.randomUUID(), "doneAt", before.minusSeconds(1), "sentAt", Instant.now());
    arif.api().post("/delivery/stops/" + shop.wayBack(waits) + "/handover", "tap", tap, "due", 140, "cash", 140, "receivedBy", "Mina").ok();
    var after = arif.api().get("/delivery/cash").ok();
    assertThat(after.money("$.expected")).isEqualByComparingTo("0");
    assertThat(after.<Boolean>read("$.envelopes[0].red")).isFalse();
    assertThat(after.money("$.envelopes[0].difference")).isEqualByComparingTo("0");
  }

  // ── Money that goes out ──────────────────────────────────────────────────────

  /** AD-12: the sum is the accepted pieces times their rates, and nobody is paid twice for a day. */
  @Test
  void nobodyIsPaidTwiceForTheSameDays() {
    var shop = shop();
    var shafiq = staff(UserRole.ironer);
    var selim = staff(UserRole.stain_expert);
    var rashed = shop.accounts().api();
    UUID pant = shop.clothing("Pant");
    if (rashed.get("/admin/ironing-rates").ok().<List<Object>>read("$[?(@.clothing=='Pant' && @.rate != null)]").isEmpty()) {
      shop.owner().api().put("/admin/ironing-rates/" + pant, "rate", 7, "from", Shop.day(-3), "reason", "First").ok();
    }
    ironed(shop, shafiq, 4);
    var days = "from=" + Shop.day(-10) + "&until=" + Shop.day(0);
    var row = "$[?(@.personId=='" + shafiq.id() + "')]";
    assertThat(rashed.get("/admin/wages?" + days).ok().<List<Number>>read(row + ".left").get(0).intValue()).isEqualTo(28);

    rashed.post("/admin/wages", wage(shafiq, -10, 0, 29)).refused(400); // more than he has earned
    rashed.post("/admin/wages", wage(shafiq, -10, 0, 20)).ok();
    var found = rashed.get("/admin/history?from=" + Shop.day(0) + "&to=" + Shop.day(0) + "&subject=expense&q=" + shafiq.name().replace(" ", "%20")).ok();
    assertThat(found.<List<String>>read("$.entries[*].about")).containsExactly(shafiq.name()); // whose pay it was
    assertThat(rashed.post("/admin/wages", wage(shafiq, -5, 0, 8)).refused(400).text("$.detail")).contains("was paid for");
    rashed.post("/admin/wages", wage(shafiq, -10, 0, 8)).ok(); // the rest for the same days
    rashed.post("/admin/wages", wage(shafiq, -10, 0, 1)).refused(400);
    rashed.post("/admin/wages", wage(shafiq, -20, 0, 1)).refused(400); // the paid days lie inside
    ironed(shop, shafiq, 1);
    rashed.post("/admin/wages", wage(shafiq, -20, 0, 8)).refused(400);
    rashed.post("/admin/wages", wage(shafiq, -20, 0, 7)).ok(); // only the new piece
    assertThat(shafiq.api().get("/shop/my-count").ok().<List<Number>>read("$.paid[*].amount").stream().mapToInt(Number::intValue).sum()).isEqualTo(35);
    assertThat(shafiq.api().get("/notifications").ok().text()).contains("Your pay: BDT 8");

    // "I did not get it" goes to the owner, and "I got it" is the signature
    String pay = "/users/me/wages/" + shafiq.api().get("/users/me/wages").ok().text("$[0].id");
    selim.api().put(pay, "received", true).refused(404);
    shafiq.api().put(pay, "received", false, "note", "Nobody gave me money").ok();
    assertThat(shop.owner().api().get("/notifications").ok().text()).contains(shafiq.name() + " did not get the pay", "Nobody gave me money");
    assertThat(kindOf(shop.owner(), shafiq.name() + " did not get the pay")).isEqualTo("staff_pay");
    assertThat(shafiq.api().put(pay, "received", true).ok().text("$[0].notReceived")).isEqualTo("Nobody gave me money");
    shafiq.api().put(pay, "received", false).refused(400);

    rashed.post("/admin/wages", wage(selim, -30, 0, 15000)).ok(); // a monthly wage is not counted in pieces
    rashed.post("/admin/wages", wage(shop.accounts(), -30, 0, 20000)).refused(400); // not the own one
    rashed.post("/admin/wages", wage(selim, 1, 5, 100)).refused(400);
    shafiq.api().get("/admin/wages?" + days).refused(403);
    assertThat(rashed.get("/admin/expenses/people").ok().<List<String>>read("$[*].name")).contains(shafiq.name()); // who can take money for something
  }

  // ── Money that goes back ─────────────────────────────────────────────────────

  /** AD-06: paid with bKash, cancelled, and given back once. */
  @Test
  void whatWasPaidTooMuchGoesBackOnce() {
    var shop = shop();
    var customer = customer();
    var rashed = shop.accounts().api();
    rashed.post("/admin/cash/transfers", "from", "owner", "to", "bkash", "amount", 500, "reason", "For the tests").ok();
    UUID order = shop.book(customer, shop.item(5, "Shirt", "Iron"));
    var refund = Api.fields("amount", 140, "method", "bkash", "transactionId", number(), "reason", "Cancelled before the pickup");
    rashed.post("/admin/orders/" + order + "/refunds", refund).refused(400); // nothing was paid
    customer.api().post("/orders/" + order + "/payments/bkash", "transactionId", number(), "payerPhone", "01711111111").ok();
    rashed.put("/payments/" + rashed.get("/orders/" + order + "/payments").ok().text("$[0].id") + "/verify").ok();
    rashed.post("/admin/orders/" + order + "/refunds", refund).refused(400); // it is paid, but not too much
    customer.api().put("/orders/" + order + "/cancel").ok();
    var row = "$.toGiveBack[?(@.orderId=='" + order + "')]";
    var list = rashed.get("/admin/refunds").ok();
    assertThat(list.<List<Number>>read(row + ".amount").get(0).intValue()).isEqualTo(140);
    assertThat(list.<List<String>>read(row + ".bkash")).containsExactly("01711111111");
    assertThat(list.<List<Number>>read(row + ".paid").get(0).intValue()).isEqualTo(140);
    assertThat(list.<List<String>>read(row + ".claim")).containsOnlyNulls();

    shop.operations().api().post("/admin/orders/" + order + "/refunds", refund).refused(403);
    rashed.post("/admin/orders/" + order + "/refunds", "amount", 141, "method", "bkash", "transactionId", number(), "reason", "Test").refused(400);
    rashed.post("/admin/orders/" + order + "/refunds", "amount", 140, "method", "cash", "reason", "Test").refused(400); // who signed?
    assertThat(rashed.post("/admin/orders/" + order + "/refunds", refund).ok().money("$.money.due")).isEqualByComparingTo("0");
    rashed.post("/admin/orders/" + order + "/refunds", refund).refused(400);
    var seen = customer.api().get("/orders/" + order + "/refunds").ok();
    assertThat(seen.<List<Number>>read("$.refunds[*].amount").stream().map(Number::intValue)).containsExactly(140);
    waitUntil(() -> outbox.smsTo(customer.phone()).stream().anyMatch(sms -> sms.text().contains("BDT 140 sent by bKash")));
    customer().api().get("/orders/" + order + "/refunds").refused(404);
    assertThat(refusedBy("insert into refunds (order_id, kind, amount, reason, method, requested_by) values (?, 'bill', 1, 'Twice', 'bkash', ?)", order, shop.accounts().id()))
        .contains("already going back");

    // Typed wrong: struck out, and then the right one
    String id = seen.text("$.refunds[0].id");
    assertThat(refusedBy("update refunds set amount = 100 where id = ?::uuid", id)).isNotEmpty();
    assertThat(rashed.put("/admin/refunds/" + id + "/strike-out", "reason", "It was in cash").ok().money("$.money.due")).isEqualByComparingTo("-140");
    rashed.put("/admin/refunds/" + id + "/strike-out", "reason", "Again").refused(400);
    var history = rashed.get("/admin/orders/" + order + "/history").ok();
    assertThat(history.<List<String>>read("$[?(@.subject=='refund struck out')].by")).containsExactly(shop.accounts().name());
    assertThat(history.<List<String>>read("$[?(@.subject=='refund struck out')].reason")).containsExactly("It was in cash");
    fill(shop, 200);
    rashed.post("/admin/orders/" + order + "/refunds", "amount", 140, "method", "cash", "signedBy", "Kamal", "reason", "No bKash").ok();
    assertThat(customer.api().get("/orders/" + order + "/refunds").ok().<List<String>>read("$.refunds[*].proof")).containsExactly("Kamal");
    assertThat(rashed.get("/orders/" + order + "/refunds").ok().<List<Object>>read("$.refunds")).hasSize(2);
  }

  /** One number of bKash is one movement of money, in or out. */
  @Test
  void aRefundNeedsANumberThatIsNotUsedYet() {
    var shop = shop();
    var customer = customer();
    var rashed = shop.accounts().api();
    rashed.post("/admin/cash/transfers", "from", "owner", "to", "bkash", "amount", 500, "reason", "For the tests").ok();
    UUID order = shop.book(customer, shop.item(5, "Shirt", "Iron"));
    String paidWith = number();
    customer.api().post("/orders/" + order + "/payments/bkash", "transactionId", paidWith).ok();
    rashed.put("/payments/" + rashed.get("/orders/" + order + "/payments").ok().text("$[0].id") + "/verify").ok();
    customer.api().put("/orders/" + order + "/cancel").ok();
    var path = "/admin/orders/" + order + "/refunds";
    var refund = Api.fields("amount", 40, "method", "bkash", "transactionId", paidWith.toLowerCase(), "reason", "Cancelled");
    assertThat(rashed.post(path, refund).refused(409).text("$.rule")).isEqualTo("bkash_number_once");
    String sent = number();
    refund.put("transactionId", sent);
    rashed.post(path, refund).ok();
    rashed.post(path, refund).refused(409); // the same number once more
    // The customer has this number on the phone, and it does not pay the next order
    UUID next = shop.book(customer, shop.item(1, "Shirt", "Iron"));
    customer.api().post("/orders/" + next + "/payments/bkash", "transactionId", sent).refused(409);
    // Struck out it is free again
    rashed.put("/admin/refunds/" + rashed.get("/orders/" + order + "/refunds").ok().text("$.refunds[0].id") + "/strike-out", "reason", "Wrong amount").ok();
    refund.put("amount", 140);
    assertThat(rashed.post(path, refund).ok().money("$.money.due")).isEqualByComparingTo("0");
  }

  /** In the pocket of the delivery man, and in an envelope that is counted already. */
  @Test
  void wrongCashIsCorrectedWhereItIs() {
    var shop = shop();
    var arif = staff(UserRole.delivery_man);
    var rashed = shop.accounts().api();
    UUID order = paidInCash(shop, arif, 5, 140);
    String payment = rashed.get("/orders/" + order + "/payments").ok().text("$[0].id");
    var strike = "/payments/" + payment + "/strike-out";
    arif.api().put(strike, "reason", "Wrong", "amount", 100).refused(403);
    rashed.put(strike, "reason", "Wrong amount", "amount", 100).ok();
    var mine = arif.api().get("/delivery/cash").ok();
    assertThat(mine.money("$.expected")).isEqualByComparingTo("100");
    assertThat(arif.api().get("/notifications").ok().text()).contains("Cash on your name corrected", "BDT 100 in cash, not BDT 140.", "Wrong amount");
    // The accounts admin counts the cash too, so the owner hears when it gets less
    String told = "Payment made smaller: " + shop.seenByOffice(order).text("$.orderNumber");
    assertThat(shop.owner().api().get("/notifications").ok().<List<String>>read("$[?(@.title=='" + told + "')].body"))
        .containsExactly("BDT 100 in cash, not BDT 140. Corrected by " + shop.accounts().name() + ": Wrong amount");

    String envelope = arif.api().post("/delivery/cash/envelopes", envelope(100, 100)).ok().text("$.envelopes[0].id");
    rashed.put("/admin/cash/envelopes/" + envelope + "/count", "amount", 90).ok();
    List<String> second = rashed.get("/orders/" + order + "/payments").ok().read("$[?(@.state=='received')].id");
    rashed.put("/payments/" + second.get(0) + "/strike-out", "reason", "It was 90", "amount", 90).ok();
    var after = arif.api().get("/delivery/cash").ok();
    assertThat(after.money("$.expected")).isEqualByComparingTo("0"); // nothing is missing any more
    assertThat(after.money("$.envelopes[0].difference")).isEqualByComparingTo("0");
    assertThat(after.<Boolean>read("$.envelopes[0].red")).isFalse();
    assertThat(rashed.get("/orders/" + order + "/payments").ok().<List<String>>read("$[?(@.state=='received')].cashIsWith")).containsExactly("in the shop, counted by " + shop.accounts().name());
  }

  /** AD-05: the owner decides 3,500 taka for a suit. That goes out once, and beside it the 400 taka for the work. */
  @Test
  void aCompensationIsPaidOnceAndNeverMoreThanDecided() {
    var shop = shop();
    var imran = customer();
    var rashed = shop.accounts().api();
    UUID order = shop.packed(imran, shop.item(1, "Suit (coat and trousers)", "Dry Clean"));
    shop.handOut(order, 400).ok();
    shop.handOver(order, 400, 400, null, null).ok();
    UUID claim = imran.api().post("/orders/" + order + "/issues", "type", "damage", "description", "Burned", "itemId", shop.seenByOffice(order).text("$.items[0].id")).ok().id();
    var path = "/admin/issues/" + claim + "/payments";
    rashed.post(path, "amount", 1, "method", "bkash", "transactionId", number(), "reason", "Too early").refused(400);
    shop.owner().api().put("/admin/issues/" + claim + "/decision", "solution", "money", "amount", 3500, "answer", "We are sorry").ok();
    rashed.post("/admin/cash/transfers", "from", "owner", "to", "bkash", "amount", 5000, "reason", "For the tests").ok();
    var row = "$.toPay[?(@.issueId=='" + claim + "')].amount";
    rashed.post(path, "amount", 3000, "method", "bkash", "transactionId", number(), "reason", "First part").ok();
    rashed.post(path, "amount", 501, "method", "bkash", "transactionId", number(), "reason", "Too much").refused(400);
    assertThat(rashed.get("/admin/refunds").ok().<List<Number>>read(row).get(0).intValue()).isEqualTo(500);
    shop.owner().api().put("/admin/issues/" + claim + "/withdraw", "text", "Found").refused(400); // money went out already
    assertThat(rashed.post(path, "amount", 500, "method", "bkash", "transactionId", number(), "reason", "The rest").ok().<List<Number>>read(row)).isEmpty();
    // The compensation is not the bill: the price of the work goes back as well, and only that
    var bill = "/admin/orders/" + order + "/refunds";
    rashed.post(bill, "amount", 401, "method", "bkash", "transactionId", number(), "reason", "Test").refused(400);
    assertThat(rashed.post(bill, "amount", 400, "method", "bkash", "transactionId", number(), "reason", "The work").ok().money("$.money.due")).isEqualByComparingTo("0");
    assertThat(imran.api().get("/orders/" + order + "/issues").ok().money("$[0].paid")).isEqualByComparingTo("3500");
    // Typed wrong: it is open again
    List<String> sent = rashed.get("/orders/" + order + "/refunds").ok().read("$.refunds[?(@.amount == 500)].id");
    rashed.put("/admin/refunds/" + sent.get(0) + "/strike-out", "reason", "It was in cash").ok();
    assertThat(rashed.get("/admin/refunds").ok().<List<Number>>read(row).get(0).intValue()).isEqualTo(500);
  }

  /** AD-06: the operations admin can give 100 taka but not 101, also not in two steps. */
  @Test
  void aCreditHasALimitAndIsTakenOffTheNextOrder() {
    var shop = shop();
    var nusrat = customer();
    var farzana = shop.operations().api();
    UUID late = shop.deliveredOrder(nusrat);
    var give = "/admin/orders/" + late + "/credits";
    farzana.post(give, "amount", 101, "reason", "Late, and nobody called").refused(400);
    farzana.post(give, "amount", 60.5, "reason", "Late, and nobody called").refused(400); // nobody pays half a taka
    farzana.post(give, "amount", 60, "reason", "Late, and nobody called").ok();
    assertThat(farzana.post(give, "amount", 41, "reason", "Once more").refused(400).text("$.detail")).contains("BDT 60 of it are given already");
    farzana.post(give, "amount", 40, "reason", "Once more").ok();
    assertThat(shop.accounts().api().get("/notifications").ok().text()).contains("Credit of BDT 60");
    nusrat.api().post(give, "amount", 40, "reason", "For me").refused(403);
    assertThat(nusrat.api().get("/users/me/credits").ok().<List<Object>>read("$")).hasSize(2);
    assertThat(nusrat.api().get("/users/me/credits").ok().text()).doesNotContain(shop.operations().name());

    // 140 taka: both credits are used, and the total is 40
    var items = List.of(shop.item(5, "Shirt", "Iron"));
    var quote = nusrat.api().post("/orders/quote", "items", items).ok();
    assertThat(quote.money("$.creditAmount")).isEqualByComparingTo("100");
    assertThat(quote.money("$.total")).isEqualByComparingTo("40");
    assertThat(nusrat.api().post("/orders/quote", "items", items, "useCredit", false).ok().money("$.total")).isEqualByComparingTo("140");
    UUID order = shop.book(nusrat, shop.item(5, "Shirt", "Iron"));
    assertThat(nusrat.api().get("/users/me/credits").ok().<List<Object>>read("$")).isEmpty();
    nusrat.api().put("/orders/" + order + "/cancel").ok();
    assertThat(nusrat.api().get("/users/me/credits").ok().<List<Object>>read("$")).hasSize(2); // back again

    // At the door there is only one shirt: 60 taka, so only the credit that is needed is used
    UUID small = shop.book(nusrat, shop.item(5, "Shirt", "Iron"));
    shop.delivery().api().post("/delivery/stops/" + shop.pickup(small) + "/count", shop.count(small, 0, 1)).ok();
    assertThat(shop.seenBy(nusrat, small).money("$.creditAmount")).isEqualByComparingTo("60");
    assertThat(nusrat.api().get("/users/me/credits").ok().<List<Number>>read("$[*].amount").stream().map(Number::intValue)).containsExactly(40);

    // One credit is good for one order, and the page says what would be lost
    shop.accounts().api().post(give, "amount", 300, "reason", "A lost shirt").ok();
    var lost = nusrat.api().post("/orders/quote", "items", List.of(shop.item(1, "Shirt", "Iron"))).ok();
    assertThat(lost.money("$.total")).isEqualByComparingTo("0");
    assertThat(lost.money("$.creditLost")).isEqualByComparingTo("280");
    assertThat(customer().api().post("/orders/quote", "items", items).ok().money("$.creditAmount")).isEqualByComparingTo("0");
  }

  @Test
  void aCreditEndsAndCanBeTakenBackBeforeItIsUsed() {
    var shop = shop();
    var nusrat = customer();
    UUID order = shop.book(nusrat, shop.item(1, "Shirt", "Iron"));
    db.update("insert into credits (customer_id, amount, reason, given_by, expires_on, from_order_id) values (?, 50, 'Old', ?, ?::date, ?)", nusrat.id(), shop.accounts().id(), Shop.day(-1), order);
    assertThat(nusrat.api().get("/users/me/credits").ok().<List<Object>>read("$")).isEmpty();
    var accounts = shop.accounts().api();
    String credit = accounts.post("/admin/orders/" + order + "/credits", "amount", 50, "reason", "Wrong customer").ok().text("$.id");
    shop.operations().api().put("/admin/credits/" + credit + "/strike-out", "reason", "Not mine").refused(400);
    accounts.put("/admin/credits/" + credit + "/strike-out", "reason", "It was for somebody else").ok();
    accounts.put("/admin/credits/" + credit + "/strike-out", "reason", "Again").refused(400);
    assertThat(accounts.get("/admin/orders/" + order + "/history").ok().<List<String>>read("$[?(@.subject=='credit struck out')].reason")).containsExactly("It was for somebody else");
    assertThat(nusrat.api().get("/users/me/credits").ok().<List<Object>>read("$")).isEmpty();
    assertThat(accounts.get("/admin/refunds").ok().<List<String>>read("$.credits[?(@.fromOrderId=='" + order + "')].state")).containsExactlyInAnyOrder("struck_out", "ended");
  }

  // ── Small steps ──────────────────────────────────────────────────────────────

  /** So that there is something to spend. */
  private static void fill(Shop shop, int amount) {
    shop.accounts().api().post("/admin/cash/transfers", "from", "owner", "to", "shop_cash", "amount", amount, "reason", "For the tests").ok();
  }

  /** This delivery man brings back so many shirts. */
  private UUID onTheWayTo(Shop shop, Person man, int shirts, int due) {
    UUID order = shop.packed(customer(), shop.item(shirts, "Shirt", "Iron"));
    shop.give(shop.wayBack(order), man).ok();
    shop.handOut(order, due).ok();
    return order;
  }

  private UUID paidInCash(Shop shop, Person man, int shirts, int due) {
    UUID order = onTheWayTo(shop, man, shirts, due);
    man.api().post("/delivery/stops/" + shop.wayBack(order) + "/handover", "tap", Shop.tap(0), "due", due, "cash", due, "receivedBy", "Mina").ok();
    return order;
  }

  private void ironed(Shop shop, Person ironer, int pants) {
    UUID order = shop.inTheShop(customer(), shop.item(pants, "Pant", "Iron"));
    shop.open(order, pants).ok();
    UUID part = shop.part(order, "laundry");
    shop.shiftLead().api().post("/shop/parts/" + part + "/next", "from", "sorted", "ironerId", ironer.id()).ok();
    ironer.api().post("/shop/parts/" + part + "/ironed").ok();
    shop.ready(part).ok();
  }

  /** As if it was taken on an earlier day. */
  private void cashOn(String day, UUID order, Person man, int amount) {
    db.update("""
        insert into payments (order_id, method, amount, paid_by_name, collected_by, cash_holder_id, collected_at, business_day)
        values (?, 'cash', ?, 'Mina', ?, ?, now(), ?::date)""", order, amount, man.id(), man.id(), day);
  }

  private static Map<String, Object> envelope(int expected, int amount) {
    return Api.fields("expected", expected, "amount", amount, "handedTo", "box", "waiting", 0);
  }

  private static String handIn(Person man, int expected, int amount) {
    return man.api().post("/delivery/cash/envelopes", envelope(expected, amount)).ok().text("$.envelopes[0].id");
  }

  private static Answer count(Shop shop, String envelope, int amount) {
    return shop.accounts().api().put("/admin/cash/envelopes/" + envelope + "/count", "amount", amount).ok();
  }

  private static Map<String, Object> wage(Person person, int from, int until, int amount) {
    return Api.fields("personId", person.id(), "from", Shop.day(from), "until", Shop.day(until), "amount", amount, "paidFrom", "owner");
  }

  private static String cashIsWith(Shop shop, UUID order) {
    return shop.accounts().api().get("/orders/" + order + "/payments").ok().text("$[0].cashIsWith");
  }

  private static String number() {
    return "C7" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
  }

  private String refusedBy(String sql, Object... values) {
    try {
      db.update(sql, values);
      return "";
    } catch (DataAccessException ex) {
      return ex.getMessage();
    }
  }
}
