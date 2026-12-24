package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.support.Api;
import com.ironman.support.Shop;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OrderTest extends ApiTest {

  @Test
  void oneOrderGoesFromBookingToPaidAndEveryRoleUsesItsOwnScreen() {
    var shop = shop();
    var customer = customer();
    var booked = shop.tryToBook(customer, null, shop.item(5, "Shirt", "Iron")).ok();
    UUID order = booked.id();
    assertThat(booked.text("$.orderNumber")).matches("IRM-\\d{8}-\\d{4}");
    assertThat(booked.money("$.totalAmount")).isEqualByComparingTo("100");
    assertThat(shop.admin().api().get("/notifications").ok().text()).contains(booked.text("$.orderNumber"));

    UUID pickup = shop.onTheWayToCollect(order);
    assertThat(shop.delivery().api().get("/delivery/assignments").ok().<List<String>>read("$[?(@.id=='" + pickup + "')].address").get(0))
        .contains("House 7, Road 3");
    String item = shop.delivery().api().get("/orders/" + order + "/items").ok().text("$[0].id");
    shop.delivery().api().put("/delivery/assignments/" + pickup + "/reconcile",
        "items", List.of(Api.fields("itemId", item, "actualQuantity", 4)), "notes", "One shirt less").ok();
    assertThat(shop.seenBy(customer, order).money("$.totalAmount")).isEqualByComparingTo("80");
    shop.delivery().api().put("/delivery/assignments/" + pickup + "/complete").ok();

    shop.work(order, shop.ironer(), "iron");
    UUID delivery = shop.onTheWayToDeliver(order);
    customer.api().patch("/orders/" + order + "/customer-payment-confirm").ok();
    shop.delivery().api().patch("/orders/" + order + "/delivery-payment-confirm").ok();
    shop.delivery().api().put("/delivery/assignments/" + delivery + "/complete").ok();
    shop.delivery().api().post("/delivery/payments", "orderId", order, "amount", 80, "paymentType", "cod_delivery").ok();

    var paid = shop.seenBy(customer, order);
    assertThat(paid.text("$.status")).isEqualTo("delivered");
    assertThat(paid.text("$.paymentStatus")).isEqualTo("paid");
    assertThat(paid.money("$.paidAmount")).isEqualByComparingTo("80");
    assertThat(customer.api().get("/orders/" + order + "/tracking").ok().<List<String>>read("$[*].status"))
        .contains("pending", "confirmed", "pickup_assigned", "picked_up", "in_iron", "iron_complete", "ready",
            "delivery_assigned", "out_for_delivery", "delivered");
    assertThat(visitor().get("/tracking/" + paid.text("$.orderNumber")).ok().<Integer>read("$.length()")).isGreaterThan(8);
    assertThat(customer.api().get("/notifications").ok().<Integer>read("$.length()")).isGreaterThan(5);
    outbox.waitFor(customer.email(), "Delivered");
  }

  @Test
  void washingAndDryCleaningHaveTheirOwnPeople() {
    var shop = shop();
    var customer = customer();
    UUID washed = shop.book(customer, shop.item(3, "Shirt", "Wash+Iron"));
    shop.collect(washed);
    shop.work(washed, shop.washer(), "wash");
    UUID iron = shop.assign(washed, shop.ironer(), "iron").ok().id();
    shop.ironer().api().put("/worker/assignments/" + iron + "/start").ok();
    shop.ironer().api().put("/worker/assignments/batch-complete", "assignmentIds", List.of(iron.toString()), "notes", "Done").ok();
    assertThat(shop.seenBy(customer, washed).text("$.status")).isEqualTo("iron_complete");

    UUID cleaned = shop.book(customer, shop.item(1, "Suit", "Dry Clean"));
    shop.collect(cleaned);
    shop.assign(cleaned, shop.washer(), "dry_clean").refused(400);
    shop.work(cleaned, shop.dryCleaner(), "dry_clean");
    assertThat(shop.seenBy(customer, cleaned).text("$.status")).isEqualTo("dry_clean_complete");
  }

  @Test
  void anOrderIsCancelledOnlyBeforeItIsCollected() {
    var shop = shop();
    var customer = customer();
    UUID early = shop.book(customer, shop.item(1, "Pant", "Iron"));
    customer.api().put("/orders/" + early + "/cancel").ok();
    assertThat(shop.seenBy(customer, early).text("$.status")).isEqualTo("cancelled");

    UUID late = shop.book(customer, shop.item(1, "Pant", "Iron"));
    shop.collect(late);
    customer.api().put("/orders/" + late + "/cancel").refused(400);
  }

  @Test
  void theDayIsMovedByTheCustomer() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.book(customer, shop.item(1, "Shirt", "Wash"));
    customer.api().patch("/orders/" + order + "/reschedule", "preferredPickupDate", Shop.day(2),
        "preferredPickupTimeSlot", "18:00-20:00", "reason", "Not at home").ok();
    var moved = shop.seenBy(customer, order);
    assertThat(moved.text("$.preferredPickupDate")).isEqualTo(Shop.day(2));
    assertThat(moved.text("$.preferredPickupTimeSlot")).isEqualTo("18:00-20:00");
  }

  @Test
  void nobodyHomeIsRecordedWithTheReason() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.book(customer, shop.item(1, "Shirt", "Iron"));
    shop.collect(order);
    shop.work(order, shop.ironer(), "iron");
    UUID delivery = shop.onTheWayToDeliver(order);
    shop.delivery().api().patch("/delivery/assignments/" + delivery + "/fail", "reason", "Nobody home").ok();
    assertThat(shop.seenBy(customer, order).text("$.status")).isEqualTo("delivery_failed");
    assertThat(customer.api().get("/notifications").ok().text()).contains("Nobody home");
  }

  @Test
  void ordersAndTasksOfOthersStayClosed() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.book(customer, shop.item(1, "Shirt", "Iron"));
    var stranger = customer().api();
    stranger.get("/orders/" + order).refused(404);
    stranger.get("/orders/" + order + "/payments").refused(404);
    stranger.put("/orders/" + order + "/cancel").refused(404);
    assertThat(stranger.get("/orders").ok().<Integer>read("$.length()")).isZero();
    assertThat(stranger.get("/orders/search").ok().<Integer>read("$.totalElements")).isZero();
    UUID task = shop.onTheWayToCollect(order);
    shop.otherDelivery().api().put("/delivery/assignments/" + task + "/complete").refused(404);
    customer.api().get("/admin/orders").refused(403);
    shop.washer().api().get("/admin/reports/summary").refused(403);
    visitor().get("/orders/" + order).refused(401);
  }

  @Test
  void thePriceIsAskedBeforeBookingAndTheSlotsAreShown() {
    var shop = shop();
    var customer = customer();
    var quote = customer.api().post("/orders/quote", "items", List.of(shop.item(2, "Shirt", "Wash"), shop.item(1, "Suit", "Dry Clean"))).ok();
    assertThat(quote.money("$.total")).isEqualByComparingTo(quote.money("$.lines[0].subtotal").add(quote.money("$.lines[1].subtotal")));
    assertThat(quote.money("$.lines[0].unitPrice")).isEqualByComparingTo("35");
    var slots = visitor().get("/services/slots?date=" + Shop.day(1)).ok();
    assertThat(slots.<List<String>>read("$.pickup[*].slot")).contains("10:00-12:00", "18:00-20:00");
    assertThat(visitor().get("/services/pricing").ok().<Integer>read("$.length()")).isGreaterThan(20);
  }
}
