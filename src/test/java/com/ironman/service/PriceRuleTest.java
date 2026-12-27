package com.ironman.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.model.Coupon;
import com.ironman.model.DiscountType;
import com.ironman.model.ShopSettings;
import com.jayway.jsonpath.JsonPath;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/** The website tests its own copy of the rule with the same examples. tools/check.mjs compares the two files. */
class PriceRuleTest {

  @TestFactory
  Stream<DynamicTest> theExamples() throws IOException {
    List<Map<String, Object>> examples = JsonPath.read(Files.readString(Path.of("src/test/resources/price-examples.json")), "$");
    assertThat(examples).hasSizeGreaterThan(10);
    return examples.stream().map(example -> DynamicTest.dynamicTest((String) example.get("name"), () -> {
      List<List<Number>> lines = JsonPath.read(example, "$.lines");
      BigDecimal services = PriceRule.services(lines.stream()
          .map(line -> new PriceRule.Line(line.get(0).intValue(), new BigDecimal(line.get(1).toString()))).toList());
      BigDecimal discount = example.containsKey("coupon") ? PriceRule.discount(services, coupon(JsonPath.read(example, "$.coupon"))) : BigDecimal.ZERO;
      var bill = PriceRule.bill(services, numbers(example), example.containsKey("sameDay"), money(example, "extraTrips"), discount, money(example, "credit"));
      assertThat(bill.services()).isEqualByComparingTo(money(example, "services"));
      assertThat(bill.delivery()).isEqualByComparingTo(money(example, "delivery"));
      assertThat(bill.sameDay()).isEqualByComparingTo(money(example, "extra"));
      assertThat(bill.discount()).isEqualByComparingTo(money(example, "discount"));
      assertThat(bill.credit()).isEqualByComparingTo(money(example, "credited"));
      assertThat(bill.total()).isEqualByComparingTo(money(example, "total"));
    }));
  }

  private static ShopSettings numbers(Map<String, Object> example) {
    var numbers = new ShopSettings();
    numbers.setDeliveryChargeOn(!example.containsKey("freePickup"));
    numbers.setDeliveryCharge(new BigDecimal("40"));
    numbers.setFreeDeliveryFrom(new BigDecimal("300"));
    if (example.containsKey("sameDay")) {
      Map<String, Object> sameDay = JsonPath.read(example, "$.sameDay");
      numbers.setSameDayType(DiscountType.valueOf((String) sameDay.get("type")));
      numbers.setSameDayValue(money(sameDay, "value"));
    }
    return numbers;
  }

  private static Coupon coupon(Map<String, Object> example) {
    var coupon = new Coupon();
    coupon.setDiscountType(DiscountType.valueOf((String) example.get("type")));
    coupon.setDiscountValue(money(example, "value"));
    coupon.setMinOrderAmount(money(example, "least"));
    coupon.setMaxDiscountAmount(example.containsKey("most") ? money(example, "most") : null);
    return coupon;
  }

  private static BigDecimal money(Map<String, Object> example, String name) {
    return new BigDecimal(example.getOrDefault(name, 0).toString());
  }
}
