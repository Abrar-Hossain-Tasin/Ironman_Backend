package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class AfterDeliveryTest extends ApiTest {

  @Test
  void aCustomerReviewsAnOrderOnce() {
    var shop = shop();
    var customer = customer();
    UUID waiting = shop.book(customer, shop.item(1, "Shirt", "Iron"));
    customer.api().post("/orders/" + waiting + "/review", "overallRating", 5).refused(400);
    UUID order = shop.deliveredOrder(customer);
    customer.api().post("/orders/" + order + "/review", "overallRating", 4, "serviceRating", 5, "deliveryRating", 3,
        "comment", "Sharp crease").ok();
    customer.api().post("/orders/" + order + "/review", "overallRating", 1).refused(400);
    assertThat(customer.api().get("/orders/" + order + "/review").ok().text("$.comment")).isEqualTo("Sharp crease");
    var admin = shop.operations().api();
    assertThat(admin.get("/admin/staff/" + shop.delivery().id() + "/reviews").ok().text()).contains("Sharp crease");
    assertThat(Double.parseDouble(admin.get("/admin/staff/" + shop.delivery().id() + "/rating").ok().text())).isBetween(1.0, 5.0);
  }

  /** The website sent "damaged", which the backend does not know. "damage" is the word. */
  @Test
  void aDamagedPieceIsReportedAndAnswered() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.deliveredOrder(customer);
    UUID problem = customer.api().post("/orders/" + order + "/issues", "type", "damage", "description", "A hole in the sleeve").ok().id();
    assertThat(shop.seenBy(customer, order).text("$.status")).isEqualTo("disputed");
    var admin = shop.operations().api();
    assertThat(admin.get("/admin/issues?status=open").ok().text()).contains(problem.toString());
    admin.patch("/admin/issues/" + problem, "status", "resolved", "resolutionNotes", "We are sorry", "refundAmount", 40).ok();
    assertThat(customer.api().get("/orders/issues/mine").ok().text("$[0].status")).isEqualTo("resolved");
    assertThat(customer.api().get("/orders/" + order + "/issues").ok().text("$[0].resolutionNotes")).isEqualTo("We are sorry");
    customer().api().get("/orders/" + order + "/issues").refused(404);
  }

  @Test
  void theReceiptIsAPdfWithItsOwnNumberAndCanBeSent() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.deliveredOrder(customer);
    synchronized (AfterDeliveryTest.class) {
      var receipt = customer.api().get("/orders/" + order + "/receipt").ok();
      assertThat(new String(receipt.body(), 0, 5)).isEqualTo("%PDF-");
      assertThat(receipt.headers().firstValue("Content-Disposition").orElse("")).contains(".pdf");
      String number = db.queryForObject("select receipt_number from app.order_receipts where order_id = ?", String.class, order);
      assertThat(number).matches("REC-\\d{8}-\\d{4}");
      customer.api().post("/orders/" + order + "/send-receipt").ok();
      assertThat(db.queryForObject("select count(*) from app.order_receipts where order_id = ?", Integer.class, order)).isEqualTo(1);
    }
    assertThat(outbox.waitFor(customer.email(), "eceipt").attachment()).isNotEmpty();
    customer().api().get("/orders/" + order + "/receipt").refused(404);
  }
}
