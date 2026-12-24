package com.ironman.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.model.OrderStatus;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Section 4.5 of REQUIREMENTS.md once more, written down on its own. */
class OrderStepsTest {
  private static final String SHOP = "in_shop sorted cleaning ironing final_check ready";

  @ParameterizedTest
  @CsvSource({
      "booked, pickup_planned cancelled",
      "pickup_planned, booked on_the_way_to_pickup picked_up cancelled",
      "on_the_way_to_pickup, booked pickup_planned picked_up cancelled",
      "picked_up, in_shop",
      "delivery_planned, ready out_for_delivery",
      "out_for_delivery, ready delivery_planned delivered",
      "delivered, closed ready", // the rest comes later
      "closed, ''",
      "cancelled, ''",
      "in_shop, " + SHOP,
      "sorted, " + SHOP,
      "cleaning, " + SHOP,
      "ironing, " + SHOP,
      "final_check, " + SHOP,
      "ready, " + SHOP + " delivery_planned out_for_delivery",
  })
  void fromHereItGoesOnlyThere(OrderStatus from, String to) {
    List<String> wanted = Arrays.stream(to.split(" ")).filter(word -> !word.isEmpty()).sorted().toList();
    assertThat(Arrays.stream(OrderStatus.values()).filter(next -> OrderSteps.allowed(from, next)).map(Enum::name).sorted().toList())
        .isEqualTo(wanted);
  }

  @Test
  void nothingIsCancelledAfterThePickup() {
    assertThat(Arrays.stream(OrderStatus.values()).filter(from -> OrderSteps.allowed(from, OrderStatus.cancelled)))
        .containsExactlyInAnyOrderElementsOf(OrderStatus.BEFORE_PICKUP);
  }
}
