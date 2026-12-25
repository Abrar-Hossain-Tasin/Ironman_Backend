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
    assertThat(customer.api().get("/orders/" + order + "/review").status()).isEqualTo(204);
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
    UUID problem = customer.api().post("/orders/" + order + "/issues", "type", "damage", "description", "A hole in the sleeve",
        "itemId", shop.seenByOffice(order).text("$.items[0].id")).ok().id();
    var admin = shop.operations().api();
    assertThat(admin.get("/admin/issues").ok().text()).contains(problem.toString());
    shop.owner().api().put("/admin/issues/" + problem + "/decision", "solution", "repair", "answer", "We are sorry").ok();
    assertThat(customer.api().get("/orders/issues/mine").ok().text("$[0].status")).isEqualTo("resolved");
    assertThat(customer.api().get("/orders/" + order + "/issues").ok().text("$[0].answer")).isEqualTo("We are sorry");
    customer().api().get("/orders/" + order + "/issues").refused(404);
  }

  @Test
  void theReceiptIsAPdfWithItsOwnNumberAndCanBeSent() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.deliveredOrder(customer);
    UUID unpaid = shop.book(customer, shop.item(1, "Shirt", "Iron"));
    customer.api().get("/orders/" + unpaid + "/receipt").refused(400);
    var receipt = customer.api().get("/orders/" + order + "/receipt").ok();
    assertThat(new String(receipt.body(), 0, 5)).isEqualTo("%PDF-");
    assertThat(receipt.headers().firstValue("Content-Disposition").orElse("")).contains(".pdf");
    String number = db.queryForObject("select receipt_number from order_receipts where order_id = ?", String.class, order);
    assertThat(number).matches("REC-\\d{8}-\\d{4}");
    // Somebody can have typed a wrong address
    customer.api().post("/orders/" + order + "/send-receipt").refused(400);
    confirmEmail(customer);
    customer.api().post("/orders/" + order + "/send-receipt").ok();
    assertThat(db.queryForObject("select count(*) from order_receipts where order_id = ?", Integer.class, order)).isEqualTo(1);
    assertThat(outbox.waitFor(customer.email(), "eceipt").attachment()).isNotEmpty();
    db.update("update users set full_name = 'কামাল হোসেন' where id = ?", customer.id());
    customer.api().put("/users/me/language", "language", "fr").refused(400);
    customer.api().put("/users/me/language", "language", "bn").ok();
    var inBangla = customer.api().get("/orders/" + order + "/receipt").ok();
    assertThat(new String(inBangla.body(), 0, 5)).isEqualTo("%PDF-");
    customer().api().get("/orders/" + order + "/receipt").refused(404);
  }
}
