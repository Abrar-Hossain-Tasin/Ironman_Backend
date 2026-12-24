package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.support.Api;
import com.ironman.support.Api.Answer;
import java.math.BigDecimal;
import java.net.http.HttpRequest.BodyPublishers;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

/** bKash numbers, the check in the office, and the messages of a payment company. */
class PaymentTest extends ApiTest {

  @Test
  void aBkashNumberIsCheckedByTheOfficeAndCountsOnce() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.packed(customer, shop.item(5, "Shirt", "Iron"));
    String number = number();
    var pay = "/orders/" + order + "/payments/bkash";
    customer.api().post(pay, "transactionId", "12 45").refused(400);
    var paid = customer.api().post(pay, "transactionId", " " + number.toLowerCase() + " ", "payerPhone", "01711111111").ok();
    assertThat(paid.money("$.money.notChecked")).isEqualByComparingTo("140"); // the server knows how much it has to be
    assertThat(paid.money("$.money.due")).isEqualByComparingTo("0");
    customer.api().post(pay, "transactionId", number()).refused(400); // nothing is due any more
    assertThat(customer.api().get("/orders/" + order + "/payments").ok().text("$[0].state")).isEqualTo("to_check");

    var other = customer();
    UUID second = shop.book(other, shop.item(1, "Shirt", "Iron"));
    var twice = other.api().post("/orders/" + second + "/payments/bkash", "transactionId", number).refused(409);
    assertThat(twice.text("$.rule")).isEqualTo("bkash_number_once");
    assertThat(twice.text()).doesNotContain(customer.phone(), "IRM-");

    var accounts = shop.accounts().api();
    List<String> ids = accounts.get("/payments").ok().read("$.toCheck[?(@.transactionId=='" + number + "')].id");
    var check = "/payments/" + ids.get(0);
    customer.api().put(check + "/verify").refused(403);
    shop.operations().api().put(check + "/verify").refused(403);
    assertThat(accounts.put(check + "/verify").ok().text("$.checkedBy")).isEqualTo(shop.accounts().name());
    accounts.put(check + "/verify").ok(); // a second tap changes nothing
    accounts.put(check + "/not-found").refused(400);
    assertThat(shop.seenBy(customer, order).money("$.money.notChecked")).isEqualByComparingTo("0");
    assertThat(customer.api().get("/notifications").ok().<List<String>>read("$[*].title")).contains("Payment received: " + paid.text("$.orderNumber"));
    assertThat(accounts.get("/payments").ok().<List<String>>read("$.toCheck[*].id")).doesNotContain(ids.get(0));
    shop.handOut(order, 0).ok();
    shop.handOver(order, 0, null, null, null).ok(); // nothing to take
  }

  @Test
  void whatIsNotFoundIsDueAgain() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.packed(customer, shop.item(5, "Shirt", "Iron"));
    String number = number();
    customer.api().post("/orders/" + order + "/payments/bkash", "transactionId", number).ok();
    shop.handOut(order, 0).ok();
    var accounts = shop.accounts().api();
    var check = "/payments/" + accounts.get("/orders/" + order + "/payments").ok().text("$[0].id");
    accounts.put(check + "/not-found").ok();
    accounts.put(check + "/not-found").ok();
    accounts.put(check + "/verify").refused(400);
    assertThat(shop.seenBy(customer, order).money("$.money.due")).isEqualByComparingTo("140");
    String orderNumber = shop.seenByOffice(order).text("$.orderNumber");
    assertThat(customer.api().get("/notifications").ok().text()).contains("cannot find your bKash payment");
    assertThat(shop.operations().api().get("/notifications").ok().text()).contains("bKash not found: " + orderNumber);
    assertThat(shop.delivery().api().get("/notifications").ok().text()).contains("Please take money: " + orderNumber);
    // The number may be typed once more, where it belongs
    shop.handOver(order, 140, null, 140, number).ok();
  }

  /** bKash shows 100 instead of 140: the wrong entry stays in the list, struck out, and the right one counts. */
  @Test
  void anotherAmountAtBkashIsWrittenDownAnew() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.book(customer, shop.item(5, "Shirt", "Iron"));
    customer.api().post("/orders/" + order + "/payments/bkash", "transactionId", number()).ok();
    var accounts = shop.accounts().api();
    accounts.put("/payments/" + accounts.get("/orders/" + order + "/payments").ok().text("$[0].id") + "/verify", "amount", 100).ok();
    var payments = customer.api().get("/orders/" + order + "/payments").ok();
    assertThat(payments.<List<String>>read("$[*].state")).containsExactlyInAnyOrder("struck_out", "received");
    assertThat(payments.<List<String>>read("$[?(@.state=='struck_out')].note").get(0)).contains("BDT 100 instead of BDT 140");
    assertThat(shop.seenBy(customer, order).money("$.money.due")).isEqualByComparingTo("40");
  }

  @Test
  void theOfficeWritesDownWhatIsPaidInTheShop() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.book(customer, shop.item(5, "Shirt", "Iron"));
    var accounts = shop.accounts().api();
    var path = "/payments/orders/" + order;
    accounts.post(path, "method", "cash", "amount", 141, "paidBy", "Mina").refused(400);
    accounts.post(path, "method", "bkash", "amount", 40, "paidBy", "Mina").refused(400);
    accounts.post(path, "method", "cash", "amount", 40, "paidBy", "Mina", "transactionId", number()).refused(400);
    accounts.post(path, "method", "cash", "amount", 100, "paidBy", "Mina", "note", "At the counter").ok();
    assertThat(db.queryForObject("select cash_holder_id from payments where order_id = ?", UUID.class, order)).isNull(); // straight into the shop
    accounts.post(path, "method", "bkash", "amount", 40, "paidBy", "Mina", "transactionId", number()).ok();
    var today = accounts.get("/payments").ok();
    assertThat(today.<List<String>>read("$.payments[?(@.orderId=='" + order + "')].method")).containsExactlyInAnyOrder("cash", "bkash");
    assertThat(today.money("$.cash")).isGreaterThanOrEqualTo(new BigDecimal(100));
    assertThat(accounts.get("/payments?from=2020-01-01&to=2020-01-31").ok().<List<Object>>read("$.payments")).isEmpty();
    // Paid, and then cancelled: the office gives it back
    customer.api().put("/orders/" + order + "/cancel").ok();
    assertThat(accounts.get("/notifications").ok().text()).contains("Money to give back", "BDT 140");
    assertThat(shop.seenBy(customer, order).money("$.money.due")).isEqualByComparingTo("-140");
  }

  @Test
  void theReportCountsOnlyMoneyThatIsThere() {
    var shop = shop();
    var accounts = shop.accounts().api();
    UUID order = shop.book(customer(), shop.item(5, "Shirt", "Iron"));
    var before = accounts.get("/admin/reports/summary").ok();
    accounts.post("/payments/orders/" + order, "method", "bkash", "amount", 140, "paidBy", "Mina", "transactionId", number()).ok();
    var after = accounts.get("/admin/reports/summary").ok();
    assertThat(after.money("$.notChecked").subtract(before.money("$.notChecked"))).isEqualByComparingTo("140");
    assertThat(after.money("$.netRevenue")).isEqualByComparingTo(before.money("$.netRevenue"));
    accounts.put("/payments/" + accounts.get("/orders/" + order + "/payments").ok().text("$[0].id") + "/verify").ok();
    assertThat(accounts.get("/admin/reports/summary").ok().money("$.netRevenue").subtract(before.money("$.netRevenue"))).isEqualByComparingTo("140");
    assertThat(shop.operations().api().get("/admin/reports/summary").ok().text("$.notChecked")).isNull();
  }

  @Test
  void aPaymentCompanyIsBelievedOnlyWithItsSignature() throws Exception {
    var shop = shop();
    var customer = customer();
    UUID order = shop.book(customer, shop.item(5, "Shirt", "Iron"));
    String number = number();
    String message = Api.json(Api.fields("orderId", order, "amount", 140, "transactionId", number, "eventId", "E-" + order));
    settle(message, "wrong secret").refused(401);
    assertThat(settle(message, "test-only-bkash-secret").ok().text("$.status")).isEqualTo("processed");
    settle(message, "test-only-bkash-secret").ok(); // the same message again
    assertThat(db.queryForObject("select count(*) from payments where order_id = ?", Integer.class, order)).isEqualTo(1);
    // It still waits for the accounts admin, like a number that was typed
    assertThat(shop.seenBy(customer, order).money("$.money.notChecked")).isEqualByComparingTo("140");
  }

  private static String number() {
    return "P" + UUID.randomUUID().toString().replace("-", "").substring(0, 11).toUpperCase();
  }

  private Answer settle(String message, String secret) throws Exception {
    String now = String.valueOf(Instant.now().getEpochSecond());
    var mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    String signature = HexFormat.of().formatHex(mac.doFinal((now + "." + message).getBytes(StandardCharsets.UTF_8)));
    var company = visitor();
    return company.send(company.request("/payment-webhooks/bkash/settlements").header("Content-Type", "application/json")
        .header("X-BKash-Timestamp", now).header("X-BKash-Signature", signature).POST(BodyPublishers.ofString(message)));
  }
}
