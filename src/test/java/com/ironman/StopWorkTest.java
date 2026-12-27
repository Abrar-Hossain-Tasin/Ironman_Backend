package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.support.Api;
import com.ironman.support.Shop;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** AD-07: cancelled after the pickup. The work stops, the customer sees what is finished and what it costs, and says yes. */
class StopWorkTest extends ApiTest {
  /** Two of five shirts are ironed: Rafi pays 40 + 40 = 80 taka, and Shafiq's count has the two shirts. */
  @Test
  void rafiPaysOnlyWhatIsFinished() {
    var shop = shop();
    var rafi = customer();
    UUID order = shop.inTheShop(rafi, shop.item(5, "Shirt", "Iron"));
    shop.open(order, 5).ok();
    UUID part = shop.part(order, "laundry");
    shop.next(part, "sorted").ok(); // to the ironing
    int before = accepted(order);

    rafi.api().put("/orders/" + order + "/cancel", "reason", "Changed my mind").refused(400);
    rafi.api().post("/admin/orders/" + order + "/stop", "text", "Changed my mind").refused(403);
    shop.operations().api().post("/admin/orders/" + order + "/stop", "text", "He travels today").ok();
    shop.operations().api().post("/admin/orders/" + order + "/stop", "text", "He travels today").refused(400);
    // Nobody goes on, and nobody can say yes to a cost that is not known
    shop.next(part, "ironing").refused(400);
    shop.ironer().api().post("/shop/parts/" + part + "/ironed").refused(400);
    answer(rafi.api(), order, true, 80).refused(400);
    assertThat(shop.seenOnBoard(order).text("$.stopped")).isEqualTo("count");

    count(shop, order, 6, 0).refused(400);
    count(shop, order, 1, 1).refused(400); // for "Iron" alone nothing is washed
    count(shop, order, 2, 0).ok();
    var seen = shop.seenBy(rafi, order);
    assertThat(seen.money("$.stopped.services")).isEqualByComparingTo("40");
    assertThat(seen.money("$.stopped.delivery")).isEqualByComparingTo("40");
    assertThat(seen.money("$.stopped.total")).isEqualByComparingTo("80");
    assertThat(seen.money("$.totalAmount")).isEqualByComparingTo("140"); // until he says yes

    answer(rafi.api(), order, true, 60).refused(400);
    answer(customer().api(), order, true, 80).refused(404);
    var agreed = answer(rafi.api(), order, true, 80).ok();
    assertThat(agreed.money("$.totalAmount")).isEqualByComparingTo("80");
    assertThat(agreed.text("$.status")).isEqualTo("final_check");
    answer(rafi.api(), order, true, 80).refused(400);

    shop.ready(part).ok();
    assertThat(accepted(order) - before).isEqualTo(2);
    shop.handOut(order, 80).ok();
    shop.handOver(order, 80, 80, null, null).ok();
    assertThat(shop.seenByOffice(order).money("$.money.due")).isEqualByComparingTo("0");
  }

  /** M4: washed and not ironed costs the price of "Wash". */
  @Test
  void washedPiecesCostTheWashing() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.inTheShop(customer, shop.item(2, "Shirt", "Wash+Iron"));
    shop.open(order, 2).ok();
    UUID part = shop.part(order, "laundry");
    shop.next(part, "sorted").ok();
    shop.next(part, "cleaning").ok();
    var wash = shop.operations().api().get("/services/pricing/" + shop.service("Wash") + "/" + shop.clothing("Shirt")).ok().money("$.price");
    shop.operations().api().post("/admin/orders/" + order + "/stop", "text", "No time").ok();
    count(shop, order, 0, 2).ok();
    assertThat(shop.seenBy(customer, order).money("$.stopped.services")).isEqualByComparingTo(wash.add(wash));
    var total = shop.seenBy(customer, order).money("$.stopped.total");
    answer(shop.operations().api(), order, true, total).ok(); // the customer said it in a call
    int before = accepted(order);
    shop.ready(part).ok();
    assertThat(accepted(order)).isEqualTo(before); // nobody has ironed them
    assertThat(shop.seenBy(customer, order).money("$.totalAmount")).isEqualByComparingTo(total);
  }

  /** M1: two trips were made, so 40 taka stay, also when the bag is still closed. */
  @Test
  void aClosedBagCostsOnlyTheTrips() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.inTheShop(customer, shop.item(1, "Shirt", "Iron"), shop.item(1, "Suit (coat and trousers)", "Dry Clean"));
    var stopped = shop.operations().api().post("/admin/orders/" + order + "/stop", "text", "Wrong bag").ok();
    assertThat(stopped.money("$.stopped.total")).isEqualByComparingTo("40");
    shop.open(order, 1, 1).refused(400);
    answer(customer.api(), order, true, 40).ok();
    shop.open(order, 1, 1).ok();
    var back = shop.seenByOffice(order);
    assertThat(back.text("$.status")).isEqualTo("final_check");
    shop.pack(order);
    assertThat(shop.seenByOffice(order).text("$.status")).isIn("ready", "delivery_planned");
    shop.handOut(order, 40).ok();
    shop.handOver(order, 40, 40, null, null).ok();
  }

  /** The customer does not want to cancel any more. Everything is as before. */
  @Test
  void afterANoTheWorkGoesOn() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.inTheShop(customer, shop.item(2, "Shirt", "Iron"));
    shop.open(order, 2).ok();
    shop.operations().api().post("/admin/orders/" + order + "/stop", "text", "He travels").ok();
    assertThat(shop.operations().api().get("/admin/problems").ok().<List<String>>read("$[?(@.orderId == '" + order + "')].kind")).contains("waiting_for_cancel_yes");
    count(shop, order, 0, 0).ok();
    answer(customer.api(), order, false, null).ok();
    assertThat(shop.seenBy(customer, order).text("$.stopped")).isNull();
    shop.pack(order);
    assertThat(shop.seenBy(customer, order).money("$.totalAmount")).isEqualByComparingTo("80");
    shop.operations().api().post("/admin/orders/" + order + "/stop", "text", "Too late").refused(400);
  }

  // ── Pay later ────────────────────────────────────────────────────────────────

  /** The delivery man stands at the door, and the owner answers on the phone. */
  @Test
  void theDeliveryManAsksAndOnlyTheOwnerAnswers() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.packed(customer, shop.item(1, "Shirt", "Iron"));
    shop.handOut(order, 60).ok();
    var sohel = shop.delivery().api();
    shop.otherDelivery().api().post("/orders/" + order + "/pay-later-question", "text", "She has no cash").refused(404);
    sohel.post("/orders/" + order + "/pay-later-question", "text", "She has no cash today").ok();
    sohel.post("/orders/" + order + "/pay-later-question", "text", "Hello?").refused(400);
    var waiting = shop.owner().api().get("/admin/decisions").ok();
    assertThat(waiting.<List<String>>read("$.payLater[?(@.orderId == '" + order + "')].question")).containsExactly("She has no cash today");
    shop.operations().api().put("/admin/orders/" + order + "/pay-later", "allowed", true, "reason", "I say so").refused(403);
    shop.owner().api().put("/admin/orders/" + order + "/pay-later", "allowed", false, "reason", "Not again").ok();
    assertThat(shop.owner().api().get("/admin/decisions").ok().<List<String>>read("$.payLater[*].orderId")).doesNotContain(order.toString());
    sohel.post("/orders/" + order + "/pay-later-question", "text", "She pays tomorrow for sure").ok();
    shop.owner().api().put("/admin/orders/" + order + "/pay-later", "allowed", true, "reason", "Until tomorrow").ok();
    shop.handOver(order, 60, 0, null, null).ok();
  }

  // ── Small steps ──────────────────────────────────────────────────────────────

  private static Api.Answer answer(Api who, UUID order, boolean yes, Number total) {
    return who.post("/orders/" + order + "/stop-answer", "yes", yes, "total", total);
  }

  private static Api.Answer count(Shop shop, UUID order, int finished, int washed) {
    return shop.shiftLead().api().post("/shop/orders/" + order + "/finished", "lines",
        List.of(Api.fields("itemId", shop.seenByOffice(order).text("$.items[0].id"), "finished", finished, "washed", washed)));
  }

  private int accepted(UUID order) {
    return db.queryForObject("select count(*) from piece_checks c join pieces p on p.id = c.piece_id where p.order_id = ? and c.ironer_id is not null and result = 'accepted' and struck_at is null", Integer.class, order);
  }
}
