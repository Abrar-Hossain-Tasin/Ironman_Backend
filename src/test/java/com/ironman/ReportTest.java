package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import java.util.UUID;

/** The report adds up the whole shop, so no other test may take money at the same time. */
@Isolated
class ReportTest extends ApiTest {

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

  private static String number() {
    return "R" + (100_000_000 + System.nanoTime() % 900_000_000);
  }
}
