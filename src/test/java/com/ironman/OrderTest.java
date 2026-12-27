package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.model.UserRole;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OrderTest extends ApiTest {

  @Test
  void ordersOfOthersStayClosed() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.book(customer, shop.item(1, "Shirt", "Iron"));
    var stranger = customer().api();
    for (var path : List.of("", "/items", "/tracking", "/issues")) {
      stranger.get("/orders/" + order + path).refused(404);
      customer.api().get("/orders/" + order + path).ok();
    }
    stranger.put("/orders/" + order + "/cancel").refused(404);
    assertThat(stranger.get("/orders/search").ok().<Integer>read("$.totalElements")).isZero();
    assertThat(stranger.get("/orders/search?q=" + customer.phone().substring(4)).ok().<Integer>read("$.totalElements")).isZero();
    customer.api().get("/admin/orders/" + order + "/notes").refused(403);
    shop.shiftLead().api().get("/admin/reports/summary").refused(403);
    visitor().get("/orders/" + order).refused(401);
  }

  @Test
  void aDeliveryManSeesOnlyHisOwnStopsAndOnlyThatDay() {
    var shop = shop();
    var delivery = staff(UserRole.delivery_man);
    UUID order = shop.book(customer(), shop.item(1, "Shirt", "Iron"));
    for (var path : List.of("", "/items")) {
      delivery.api().get("/orders/" + order + path).refused(404);
    }
    UUID stop = UUID.fromString(shop.operations().api().get("/orders/" + order).ok().text("$.pickup.id"));
    shop.give(stop, delivery).ok();
    assertThat(delivery.api().get("/orders/" + order).ok().text("$.pickup.place.addressLine1")).isEqualTo("House 7, Road 3");
    // The return is still planned for the usual man, so the order stays open for him as well
    shop.delivery().api().get("/orders/" + order).ok();
    shop.otherDelivery().api().get("/orders/" + order).refused(404);
    db.update("update stops set state = 'done', finished_at = now() where id = ?", stop);
    delivery.api().get("/orders/" + order).ok();
    db.update("update stops set finished_at = now() - interval '1 day' where id = ?", stop);
    delivery.api().get("/orders/" + order).refused(404);
  }

  @Test
  void theAccountsAdminSeesTheOrderWithoutTheAddress() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.book(customer, shop.item(1, "Shirt", "Iron"));
    var seen = shop.accounts().api().get("/orders/" + order).ok();
    assertThat(seen.text("$.customer.phone")).isEqualTo(customer.phone());
    for (String path : List.of("/orders/" + order, "/orders/search?q=" + customer.phone().substring(4))) {
      assertThat(shop.accounts().api().get(path).ok().text()).contains(order.toString()).doesNotContain("House 7, Road 3");
      assertThat(shop.operations().api().get(path).ok().text()).contains(order.toString(), "House 7, Road 3");
    }
  }

  @Test
  void theHistoryHasNamesOnlyForTheOffice() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.book(customer, shop.item(1, "Shirt", "Iron"));
    shop.operations().api().put("/orders/" + order + "/cancel", "reason", "The customer called").ok();
    var forTheOffice = shop.accounts().api().get("/orders/" + order + "/tracking").ok();
    assertThat(forTheOffice.<List<String>>read("$[*].status")).containsExactly("booked", "pickup_planned", "cancelled");
    assertThat(forTheOffice.text("$[2].updatedBy")).isEqualTo(shop.operations().name());
    assertThat(forTheOffice.text("$[2].description")).isEqualTo("The customer called");
    assertThat(customer.api().get("/orders/" + order + "/tracking").ok().text()).doesNotContain(shop.operations().name());
  }

  @Test
  void theStaffOfTheShopFloorOpenNoOrders() {
    var shop = shop();
    UUID order = shop.book(customer(), shop.item(1, "Shirt", "Iron"));
    for (var person : List.of(shop.shiftLead(), shop.stainExpert(), shop.ironer(), shop.packer())) {
      person.api().get("/orders/" + order).refused(403);
      person.api().get("/admin/stops").refused(403);
    }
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
        .allSatisfy(step -> assertThat(step).containsOnlyKeys("part", "status", "timestamp"));

    String wrong = digits.equals("0000") ? "1111" : "0000";
    // As somebody types it from a message
    visitor().get("/tracking/" + number.toLowerCase().replace("-", "%20") + "?phone=" + digits).ok();
    visitor().get("/tracking/" + number.replace("-", "") + "?phone=" + digits).ok();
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
  void thePriceIsAskedBeforeBooking() {
    var shop = shop();
    var customer = customer();
    var quote = customer.api().post("/orders/quote", "items", List.of(shop.item(2, "Shirt", "Wash"), shop.item(1, "Suit (coat and trousers)", "Dry Clean"))).ok();
    assertThat(quote.<List<Double>>read("$.lines[*].unitPrice")).containsExactly(35.0, 400.0);
    assertThat(quote.<List<Double>>read("$.lines[*].subtotal")).containsExactly(70.0, 400.0);
    assertThat(quote.money("$.total")).isEqualByComparingTo("470");
    var numbers = visitor().get("/services/numbers").ok();
    assertThat(numbers.money("$.deliveryCharge")).isEqualByComparingTo("40");
    assertThat(numbers.money("$.freeDeliveryFrom")).isEqualByComparingTo("300");
    assertThat(numbers.text("$.shopPhone")).isNotNull();
    shop.operations().api().post("/orders/quote", "items", List.of(shop.item(2, "Shirt", "Wash"))).ok(); // on the phone
    visitor().post("/orders/quote", "items", List.of(shop.item(2, "Shirt", "Wash"))).refused(401);
    assertThat(visitor().get("/services/pricing").ok().<Integer>read("$.length()")).isGreaterThan(20);
  }
}
