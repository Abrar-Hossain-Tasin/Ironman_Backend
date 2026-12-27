package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.model.UserRole;
import com.ironman.support.Api;
import com.ironman.support.Api.Answer;
import com.ironman.support.Shop;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

/** The money of the whole shop, so no other test may take or spend any at the same time. */
@Isolated
class MoneyDayTest extends ApiTest {

  /** OW-01: what the owner sees is what is in the envelopes, and every taka that came in is somewhere. */
  @Test
  void theOwnersScreenIsWhatIsInTheEnvelopes() throws IOException {
    var shop = shop();
    var arif = staff(UserRole.delivery_man);
    var hasan = shop.owner().api();
    var rashed = shop.accounts().api();
    rashed.post("/admin/cash/transfers", "from", "owner", "to", "shop_cash", "amount", 1000, "reason", "For the tests").ok();
    var before = hasan.get("/admin/money").ok();
    UUID order = shop.packed(customer(), shop.item(5, "Shirt", "Iron"));
    var inWork = hasan.get("/admin/money").ok();
    assertThat(due(inWork, "in_work").subtract(due(before, "in_work"))).isEqualByComparingTo("140");
    shop.give(shop.wayBack(order), arif).ok();
    shop.handOut(order, 140).ok();
    arif.api().post("/delivery/stops/" + shop.wayBack(order) + "/handover", "tap", Shop.tap(0), "due", 140, "cash", 100, "bkash", 40, "transactionId", "B" + (100_000_000 + System.nanoTime() % 900_000_000),
        "receivedBy", "Mina").ok();

    // His list says what he took at this door, and the receipt does not call the unchecked bKash paid
    assertThat(arif.api().get("/delivery/stops").ok().<List<Number>>read("$.stops[?(@.orderId=='" + order + "')].cash").get(0).intValue()).isEqualTo(100);
    assertThat(new PdfTextExtractor(new PdfReader(shop.owner().api().get("/orders/" + order + "/receipt").ok().body())).getTextFromPage(1)).containsPattern("CHECKED[^0-9]*40\\.00");

    var now = hasan.get("/admin/money").ok();
    assertThat(now.<Boolean>read("$.closed")).isFalse();
    assertThat(now.money("$.cash").subtract(before.money("$.cash"))).isEqualByComparingTo("100");
    assertThat(now.money("$.notChecked").subtract(before.money("$.notChecked"))).isEqualByComparingTo("40");
    assertThat(now.<List<Number>>read("$.places[?(@.personId=='" + arif.id() + "')].amount").get(0).intValue()).isEqualTo(100);
    assertThat(due(now, "in_work")).isEqualByComparingTo(due(before, "in_work"));

    String envelope = arif.api().post("/delivery/cash/envelopes", "expected", 100, "amount", 100, "handedTo", "accounts", "waiting", 0).ok().text("$.envelopes[0].id");
    assertThat(place(hasan.get("/admin/money").ok(), "envelope").subtract(place(before, "envelope"))).isEqualByComparingTo("100");
    rashed.put("/admin/cash/envelopes/" + envelope + "/count", "amount", 100).ok();
    var spent = rashed.post("/admin/expenses", "kind", "petrol_and_calls", "description", "Petrol", "amount", 30, "paidFrom", "shop_cash", "takenById", arif.id()).ok();
    assertThat(spent.text("$.takenBy")).isEqualTo(arif.name());
    var evening = hasan.get("/admin/money").ok();
    assertThat(place(evening, "shop_cash").subtract(place(before, "shop_cash"))).isEqualByComparingTo("70");
    assertThat(evening.money("$.left").subtract(before.money("$.left"))).isEqualByComparingTo("110"); // 100 + 40 - 30
    assertThat(evening.<List<Number>>read("$.envelopes[?(@.id=='" + envelope + "')].counted").get(0).intValue()).isEqualTo(100);
    shop.operations().api().get("/admin/money").refused(403);

    // Every taka that came in is somewhere, also if that is "paid out", and nothing is there twice
    assertThat(db.queryForObject("""
        select (select sum(amount) from money_places) - (select sum(p.amount) from payments p where p.struck_at is null and p.bkash_found is distinct from false)""", BigDecimal.class)).isEqualByComparingTo("0");
  }

  /** Before the books of a day are closed the day itself is put right. After that it stays, and the correction belongs to today. */
  @Test
  void aCorrectionLeavesAClosedDayAsItIs() {
    var shop = shop();
    var rashed = shop.accounts().api();
    var hasan = shop.owner().api();
    UUID open = paidEarlier(shop, 3);
    UUID closed = paidEarlier(shop, 4);
    rashed.put("/admin/cash/days/" + Shop.day(-4) + "/close", "note", "All right").ok();
    var before = hasan.get("/admin/money").ok();
    var reportBefore = rashed.get("/admin/reports/summary").ok();
    for (UUID payment : List.of(open, closed)) {
      rashed.put("/payments/" + payment + "/strike-out", "reason", "Wrong amount", "amount", 100).ok();
    }
    var openDay = hasan.get("/admin/money?day=" + Shop.day(-3)).ok();
    assertThat(openDay.money("$.cash")).isEqualByComparingTo("100");
    assertThat(openDay.money("$.left")).isEqualByComparingTo("100");
    var closedDay = hasan.get("/admin/money?day=" + Shop.day(-4)).ok();
    assertThat(closedDay.money("$.cash")).isEqualByComparingTo("140");
    assertThat(closedDay.money("$.left")).isEqualByComparingTo("140");
    var today = hasan.get("/admin/money").ok();
    assertThat(today.money("$.cash").subtract(before.money("$.cash"))).isEqualByComparingTo("-40");
    assertThat(today.money("$.left").subtract(before.money("$.left"))).isEqualByComparingTo("-40");
    assertThat(place(today, "shop_cash").subtract(place(before, "shop_cash"))).isEqualByComparingTo("-80");
    assertThat(rashed.get("/admin/reports/summary").ok().money("$.netRevenue").subtract(reportBefore.money("$.netRevenue"))).isEqualByComparingTo("-80");
  }

  /** Paid in the shop so many days ago. The rows of a payment never change, so it is written into the database at once. */
  private UUID paidEarlier(Shop shop, int daysAgo) {
    UUID order = shop.book(customer(), shop.item(5, "Shirt", "Iron"));
    db.queryForObject("select cast(open_day(?::date) as text)", String.class, Shop.day(-daysAgo));
    return db.queryForObject("""
        insert into payments (order_id, method, amount, paid_by_name, collected_by, collected_at, business_day)
        values (?, 'cash', 140, 'Mina', ?, now() - make_interval(days => ?), ?::date) returning id""", UUID.class, order, shop.accounts().id(), daysAgo, Shop.day(-daysAgo));
  }

  @Test
  void moneyThatGoesOutHasANameAndAMistakeStaysReadable() {
    var shop = shop();
    var rashed = shop.accounts().api();
    rashed.post("/admin/cash/transfers", "from", "owner", "to", "shop_cash", "amount", 600, "reason", "For the tests").ok();
    var soap = Api.fields("kind", "supplies", "description", "Soap", "amount", 500, "paidFrom", "shop_cash");
    rashed.post("/admin/expenses", soap).refused(400); // who took it?
    soap.put("takenByName", "Karim Store");
    shop.operations().api().post("/admin/expenses", soap).refused(403);
    BigDecimal before = shopCash(shop);
    var entry = rashed.post("/admin/expenses", soap).ok();
    assertThat(entry.text("$.paidBy")).isEqualTo(shop.accounts().name());
    assertThat(shopCash(shop)).isEqualByComparingTo(before.subtract(new BigDecimal(500)));
    rashed.put("/admin/expenses/" + entry.id() + "/strike-out", "reason", "It was 450").ok();
    rashed.put("/admin/expenses/" + entry.id() + "/strike-out", "reason", "Again").refused(400);
    assertThat(shopCash(shop)).isEqualByComparingTo(before);
    assertThat(rashed.get("/admin/expenses").ok().<List<String>>read("$[?(@.id=='" + entry.id() + "')].struck")).containsExactly("It was 450");

    soap.put("amount", 9_000_000);
    assertThat(rashed.post("/admin/expenses", soap).refused(400).text("$.detail")).contains("are in the shop's cash as far as the app knows");
    soap.putAll(Map.of("amount", 10, "kind", "wage"));
    rashed.post("/admin/expenses", soap).refused(400);
    soap.put("kind", "shortage");
    rashed.post("/admin/expenses", soap).refused(400);
    rashed.post("/admin/cash/transfers", "from", "paid_out", "to", "shop_cash", "amount", 10, "reason", "Test").refused(400);
    rashed.post("/admin/cash/transfers", "from", "shop_cash", "to", "delivery_man", "amount", 10, "reason", "Test").refused(400);
  }

  private static BigDecimal due(Answer money, String state) {
    return sum(money.read("$.due[?(@.state=='" + state + "')].amount"));
  }

  private static BigDecimal place(Answer money, String place) {
    return sum(money.read("$.places[?(@.place=='" + place + "')].amount"));
  }

  private static BigDecimal sum(List<Number> amounts) {
    return amounts.stream().map(amount -> new BigDecimal(amount.toString())).reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  private static BigDecimal shopCash(Shop shop) {
    return place(shop.accounts().api().get("/admin/cash").ok(), "shop_cash");
  }
}
