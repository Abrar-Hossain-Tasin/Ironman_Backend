package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.support.Api;
import com.ironman.support.Api.Answer;
import java.net.http.HttpRequest.BodyPublishers;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

class PaymentTest extends ApiTest {

  @Test
  void aBkashNumberCountsOnlyAfterTheOfficeHasCheckedIt() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.deliveredOrder(customer);
    String number = "BK" + order.toString().substring(0, 8);
    UUID payment = customer.api().post("/orders/" + order + "/payments/bkash", "amount", 40, "transactionId", number,
        "payerPhone", customer.phone()).ok().id();
    assertThat(shop.seenBy(customer, order).money("$.paidAmount")).isEqualByComparingTo("0");
    customer.api().post("/orders/" + order + "/payments/bkash", "amount", 40, "transactionId", number.toLowerCase()).refused(400);
    customer.api().put("/payments/" + payment + "/verify").refused(403);
    shop.accounts().api().put("/payments/" + payment + "/verify").ok();
    shop.accounts().api().put("/payments/" + payment + "/verify").ok(); // a second tap changes nothing
    assertThat(shop.seenBy(customer, order).money("$.paidAmount")).isEqualByComparingTo("40");
    assertThat(shop.seenBy(customer, order).text("$.paymentStatus")).isEqualTo("paid");
    assertThat(shop.accounts().api().get("/payments/orders/" + order).ok().<List<Boolean>>read("$[*].verified")).containsExactly(true);
    assertThat(shop.accounts().api().get("/payments/audit?limit=200").ok().text()).contains(payment.toString());
    shop.accounts().api().get("/payments/reconciliation").ok();
    assertThat(shop.accounts().api().get("/payments").ok().text()).contains(number);
  }

  @Test
  void aRefundLowersWhatWasPaid() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.deliveredOrder(customer);
    shop.delivery().api().post("/delivery/payments", "orderId", order, "amount", 40, "paymentType", "cod_delivery").ok();
    var admin = shop.accounts().api();
    admin.post("/admin/refunds/orders/" + order, "amount", 41, "reason", "Too much").refused(400);
    UUID refund = admin.post("/admin/refunds/orders/" + order, "amount", 15, "reason", "Late").ok().id();
    admin.put("/admin/refunds/" + refund + "/process").ok();
    admin.put("/admin/refunds/" + refund + "/process").refused(400);
    assertThat(shop.seenBy(customer, order).money("$.paidAmount")).isEqualByComparingTo("25");
    assertThat(customer.api().get("/orders/" + order + "/refunds").ok().text("$[0].status")).isEqualTo("processed");
    UUID failed = admin.post("/admin/refunds/orders/" + order, "amount", 5, "reason", "Late").ok().id();
    assertThat(admin.put("/admin/refunds/" + failed + "/fail", "reason", "Wrong number").ok().text("$.status")).isEqualTo("failed");
    assertThat(admin.get("/admin/refunds").ok().text()).contains(refund.toString(), failed.toString());
  }

  @Test
  void theDeliveryManSeesWhatHeCollected() {
    var shop = shop();
    UUID order = shop.deliveredOrder(customer());
    shop.delivery().api().post("/delivery/payments", "orderId", order, "amount", 40, "paymentType", "cod_delivery").ok();
    shop.delivery().api().post("/delivery/payments", "orderId", order, "amount", 1, "paymentType", "bkash_merchant").refused(400);
    assertThat(shop.delivery().api().get("/delivery/earnings").ok().text()).contains(order.toString());
    assertThat(shop.accounts().api().get("/payments/staff/" + shop.delivery().id()).ok().text()).contains(order.toString());
    shop.shiftLead().api().post("/delivery/payments", "orderId", order, "amount", 1, "paymentType", "cod_delivery").refused(403);
  }

  @Test
  void aPaymentCompanyIsBelievedOnlyWithItsSignature() throws Exception {
    var shop = shop();
    var customer = customer();
    UUID order = shop.deliveredOrder(customer);
    String message = Api.json(Api.fields("orderId", order, "amount", 40, "transactionId", "HOOK-" + order, "eventId", "E-" + order));
    settle(message, "wrong secret").refused(401);
    assertThat(settle(message, "test-only-bkash-secret").ok().text("$.status")).isEqualTo("processed");
    settle(message, "test-only-bkash-secret").ok(); // the same message again
    assertThat(shop.seenBy(customer, order).money("$.paidAmount")).isEqualByComparingTo("40");
    assertThat(shop.accounts().api().get("/payments/webhook-events").ok().text()).contains("E-" + order);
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
