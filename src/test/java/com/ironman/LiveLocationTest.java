package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.model.UserRole;
import com.ironman.support.Api.Answer;
import com.ironman.support.Person;
import com.ironman.support.Shop;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class LiveLocationTest extends ApiTest {

  @Test
  void theCustomerSeesTheDeliveryManOnTheWay() throws Exception {
    var shop = shop();
    // A delivery man of his own, because everybody has only one place at a time
    var delivery = staff(UserRole.delivery_man);
    var customer = customer();
    UUID order = shop.book(customer, shop.item(1, "Shirt", "Iron"));
    UUID stop = shop.pickup(order);
    shop.give(stop, delivery).ok();
    send(delivery, order, 23.78).refused(400); // not on the way yet
    delivery.api().post("/delivery/stops/" + stop + "/on-my-way", "tap", Shop.tap(0)).ok();
    try (var lines = stream(customer, order).body()) { // the answer begins before he has sent a place
      send(delivery, order, 23.78).ok();
      assertThat(next(lines.iterator())).contains("23.78");
    }
    assertThat(customer.api().get("/location/orders/" + order).ok().money("$.latitude")).isEqualByComparingTo("23.78");
    customer().api().get("/location/orders/" + order).refused(404);
    send(shop.otherDelivery(), order, 23.0).refused(400);
    assertThat(shop.operations().api().get("/location/all").ok().text()).contains(delivery.id().toString());

    var stream = stream(customer, order);
    assertThat(stream.statusCode()).isEqualTo(200);
    // Packed by a server in between, the next place would not arrive
    assertThat(stream.headers().firstValue("Cache-Control").orElse("")).contains("no-transform");
    try (var lines = stream.body()) {
      var reader = lines.iterator();
      assertThat(next(reader)).contains("23.78");
      send(delivery, order, 23.79).ok();
      assertThat(next(reader)).contains("23.79");
    }
  }

  private static HttpResponse<Stream<String>> stream(Person customer, UUID order) throws Exception {
    return HttpClient.newHttpClient().sendAsync(
        customer.api().request("/location/orders/" + order + "/stream").header("Accept", "text/event-stream").build(),
        BodyHandlers.ofLines()).get(5, TimeUnit.SECONDS);
  }

  private static Answer send(Person delivery, UUID order, double latitude) {
    return delivery.api().post("/delivery/location", "latitude", latitude, "longitude", 90.41, "accuracy", 12, "orderId", order);
  }

  private static String next(java.util.Iterator<String> lines) {
    String line = lines.next();
    while (!line.startsWith("data:")) {
      line = lines.next();
    }
    return line;
  }
}
