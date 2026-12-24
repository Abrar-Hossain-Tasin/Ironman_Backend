package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.model.UserRole;
import com.ironman.support.Api;
import com.ironman.support.Shop;
import java.util.List;
import java.util.Map;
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
    assertThat(shop.operations().api().get("/notifications").ok().text()).contains(booked.text("$.orderNumber"));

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
    assertThat(customer.api().get("/notifications").ok().<Integer>read("$.length()")).isGreaterThan(5);
    outbox.waitFor(customer.email(), "Delivered");
  }

  @Test
  void washingAndDryCleaningHaveTheirOwnPeople() {
    var shop = shop();
    var customer = customer();
    UUID washed = shop.book(customer, shop.item(3, "Shirt", "Wash+Iron"));
    shop.collect(washed);
    shop.work(washed, shop.shiftLead(), "wash");
    UUID iron = shop.assign(washed, shop.ironer(), "iron").ok().id();
    shop.ironer().api().put("/worker/assignments/" + iron + "/start").ok();
    shop.ironer().api().put("/worker/assignments/batch-complete", "assignmentIds", List.of(iron.toString()), "notes", "Done").ok();
    assertThat(shop.seenBy(customer, washed).text("$.status")).isEqualTo("iron_complete");

    UUID cleaned = shop.book(customer, shop.item(1, "Suit", "Dry Clean"));
    shop.collect(cleaned);
    shop.assign(cleaned, shop.ironer(), "dry_clean").refused(400);
    shop.work(cleaned, shop.stainExpert(), "dry_clean");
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
    shop.shiftLead().api().get("/admin/reports/summary").refused(403);
    visitor().get("/orders/" + order).refused(401);
  }

  @Test
  void aDeliveryManSeesOnlyHisOwnStopsAndOnlyThatDay() {
    var shop = shop();
    var delivery = staff(UserRole.delivery_man);
    UUID order = shop.book(customer(), shop.item(1, "Shirt", "Iron"));
    for (var path : List.of("", "/items", "/payments", "/payment-status", "/receipt")) {
      delivery.api().get("/orders/" + order + path).refused(404);
    }
    delivery.api().post("/delivery/payments", "orderId", order, "amount", 20, "paymentType", "cod_pickup").refused(404);
    shop.status(order, "confirmed").ok();
    UUID stop = shop.assign(order, delivery, "pickup").ok().id();
    assertThat(delivery.api().get("/orders/" + order).ok().text("$.pickupAddress.addressLine1")).isEqualTo("House 7, Road 3");
    shop.delivery().api().get("/orders/" + order).refused(404);
    delivery.api().put("/delivery/assignments/" + stop + "/accept").ok();
    delivery.api().put("/delivery/assignments/" + stop + "/start").ok();
    delivery.api().put("/delivery/assignments/" + stop + "/complete").ok();
    delivery.api().get("/orders/" + order).ok();
    assertThat(delivery.api().get("/delivery/assignments").ok().text()).contains("House 7, Road 3");

    db.update("update order_assignments set completed_at = completed_at - interval '1 day' where id = ?", stop);
    delivery.api().get("/orders/" + order).refused(404);
    assertThat(delivery.api().get("/delivery/assignments").ok().text()).doesNotContain("House 7, Road 3");
  }

  @Test
  void theAccountsAdminSeesTheOrderWithoutTheAddress() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.book(customer, shop.item(1, "Shirt", "Iron"));
    var seen = shop.accounts().api().get("/orders/" + order).ok();
    assertThat(seen.text("$.customer.phone")).isEqualTo(customer.phone());
    for (String path : List.of("/orders/" + order, "/orders", "/admin/orders", "/orders/search?size=100")) {
      assertThat(shop.accounts().api().get(path).ok().text()).contains(order.toString()).doesNotContain("House 7, Road 3");
      assertThat(shop.operations().api().get(path).ok().text()).contains(order.toString(), "House 7, Road 3");
    }
  }

  @Test
  void theShopStaffSeeNoPhoneNumberAddressOrPrice() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.book(customer, shop.item(1, "Shirt", "Iron"));
    shop.collect(order);
    shop.assign(order, shop.ironer(), "iron").ok();
    var task = shop.ironer().api().get("/worker/assignments").ok();
    assertThat(task.text()).contains(order.toString(), customer.name()).doesNotContain("House 7, Road 3", customer.phone(), customer.email());
    assertThat(task.<List<Object>>read("$[?(@.orderId=='" + order + "')].amountDue")).containsOnlyNulls();
    shop.ironer().api().get("/orders/" + order).refused(403);
  }

  @Test
  void trackingWithoutASignInNeedsTheLastDigitsAndShowsOnlyTheStatus() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.book(customer, shop.item(1, "Shirt", "Iron"));
    String number = shop.seenBy(customer, order).text("$.orderNumber");
    String digits = customer.phone().substring(10);
    var steps = visitor().get("/tracking/" + number.toLowerCase() + "?phone=" + digits).ok();
    assertThat(steps.<List<Map<String, Object>>>read("$")).isNotEmpty()
        .allSatisfy(step -> assertThat(step).containsOnlyKeys("status", "statusLabel", "timestamp"));

    String wrong = digits.equals("0000") ? "1111" : "0000";
    String answer = visitor().get("/tracking/" + number + "?phone=" + wrong).refused(404).text("$.detail");
    assertThat(visitor().get("/tracking/IRM-20200101-0001?phone=" + digits).refused(404).text("$.detail")).isEqualTo(answer);
    visitor().get("/tracking/" + number).refused(404);
    visitor().get("/tracking/" + number + "?phone=" + customer.phone().substring(1)).refused(404);
    for (int i = 0; i < 7; i++) {
      visitor().get("/tracking/" + number + "?phone=" + wrong).refused(404);
    }
    visitor().get("/tracking/" + number + "?phone=" + digits).refused(429); // ten wrong tries
  }

  @Test
  void thePriceIsAskedBeforeBookingAndTheSlotsAreShown() {
    var shop = shop();
    var customer = customer();
    var quote = customer.api().post("/orders/quote", "items", List.of(shop.item(2, "Shirt", "Wash"), shop.item(1, "Suit", "Dry Clean"))).ok();
    assertThat(quote.money("$.total")).isEqualByComparingTo(quote.money("$.lines[0].subtotal").add(quote.money("$.lines[1].subtotal")));
    assertThat(quote.money("$.lines[0].unitPrice")).isEqualByComparingTo("35");
    var slots = visitor().get("/services/slots?date=" + Shop.day(1)).ok();
    assertThat(slots.<List<String>>read("$.pickup[*].slot"))
        .containsExactly("10:00-12:00", "14:00-16:00", "16:00-18:00", "18:00-20:00", "20:00-22:00");
    assertThat(visitor().get("/services/pricing").ok().<Integer>read("$.length()")).isGreaterThan(20);
  }
}
