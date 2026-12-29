package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.repository.OrderMoneyRepository;
import com.ironman.service.OrderClosing;
import com.ironman.support.Api;
import com.ironman.support.Api.Answer;
import com.ironman.support.Shop;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** The parcel leaves the shop, is handed over at the door for the whole amount, or comes back. */
class ParcelTest extends ApiTest {

  /** The order of the plan for all of part 1: every role does its own step, and at the end the owner sees every shirt and every taka. */
  @Test
  void oneWholeOrderFromTheBookingToPaidAndClosed() {
    var shop = shop();
    var imran = customer();
    // 1 suit dry cleaned and 4 shirts washed and ironed: 600 with free delivery
    UUID order = shop.packed(imran, shop.item(1, "Suit (coat and trousers)", "Dry Clean", "hanger", null), shop.item(2, "Shirt", "Wash+Iron", "hanger", null),
        shop.item(2, "Shirt", "Wash+Iron", "fold", null));
    String number = shop.seenByOffice(order).text("$.orderNumber");
    assertThat(parcel(order).<List<Object>>read("$[?(@.orderId=='" + order + "')].['pieces', 'out', 'deliveryMan', 'due']").toString())
        .contains("\"pieces\":5", "\"out\":false", shop.delivery().name(), "600");

    assertThat(shop.handOut(order, 500).refused(400).text("$.detail")).contains("BDT 600");
    assertThat(shop.handOut(order, 600).ok().<Boolean>read("$.out")).isTrue();
    shop.handOut(order, 600).refused(400); // a second tap
    assertThat(shop.seenBy(imran, order).text("$.status")).isEqualTo("out_for_delivery");
    assertThat(shop.seenBy(imran, order).text("$.parcelWith")).isEqualTo(shop.delivery().name());
    assertThat(db.queryForMap("select direction, delivery_man_id, shop_person_id, amount_due from handovers where order_id = ? and direction = 'out_of_shop'", order))
        .containsEntry("delivery_man_id", shop.delivery().id()).containsEntry("shop_person_id", shop.packer().id())
        .containsEntry("amount_due", new BigDecimal("600.00"));
    assertThat(places(order)).containsExactly("with_delivery_man_back");

    var man = shop.delivery().api();
    var door = "/delivery/stops/" + shop.wayBack(order);
    assertThat(man.get(door).ok().money("$.due")).isEqualByComparingTo("600");
    man.post(door + "/on-my-way", "tap", Shop.tap(9)).ok();
    man.post(door + "/arrived", "tap", Shop.tap(1)).ok();
    assertThat(shop.handOver(order, 600, 600, null, null).ok().text("$.stop.state")).isEqualTo("done");

    var paid = shop.seenBy(imran, order);
    assertThat(paid.text("$.status")).isEqualTo("delivered");
    assertThat(paid.money("$.money.paid")).isEqualByComparingTo("600");
    assertThat(paid.money("$.money.due")).isEqualByComparingTo("0");
    assertThat(imran.api().get("/notifications").ok().text()).contains("Delivered: " + number, "BDT 600 paid in cash", "Neighbour Mina");
    var payment = shop.accounts().api().get("/orders/" + order + "/payments").ok();
    assertThat(payment.text("$[0].paidBy") + " / " + payment.text("$[0].collectedBy")).isEqualTo("Neighbour Mina / " + shop.delivery().name());
    assertThat(db.queryForObject("select cash_holder_id from payments where order_id = ?", UUID.class, order)).isEqualTo(shop.delivery().id());
    assertThat(places(order)).containsExactly("with_customer");
    assertThat(imran.api().get("/orders/" + order + "/tracking").ok().<List<String>>read("$[?(@.part == null)].status"))
        .containsExactly("booked", "pickup_planned", "picked_up", "in_shop", "sorted", "ready", "delivery_planned", "out_for_delivery", "delivered");

    closing.run();
    assertThat(shop.seenBy(imran, order).text("$.status")).isEqualTo("delivered"); // 48 hours to look at the clothes
    db.update("update orders set delivered_at = delivered_at - interval '48 hours' where id = ?", order);
    closing.run();
    assertThat(shop.seenBy(imran, order).text("$.status")).isEqualTo("closed");
  }

  /** T8: the packer and the delivery man hear before the door that a piece is not in the parcel. */
  @Test
  void theParcelSaysWhichPieceIsMissing() {
    var shop = shop();
    UUID order = shop.inTheShop(customer(), shop.item(2, "Shirt", "Iron"));
    shop.open(order, 2).ok();
    UUID part = shop.part(order, "laundry");
    shop.next(part, "sorted").ok();
    shop.next(part, "ironing").ok();
    List<String> pieces = shop.seenOnBoard(order).read("$.parts[*].lines[*].pieces[*].id");
    List<Integer> tags = shop.seenOnBoard(order).read("$.parts[*].lines[*].pieces[*].tag");
    shop.packer().api().post("/shop/pieces/" + pieces.get(1) + "/missing").ok();
    shop.ready(part).ok();
    String mine = "$[?(@.orderId=='" + order + "')]";
    assertThat(parcel(order).<List<Integer>>read(mine + ".missing[*].tag")).containsExactly(tags.get(1));
    assertThat(parcel(order).<List<String>>read(mine + ".missing[*].clothing")).containsExactly("Shirt");
    assertThat(parcel(order).<List<Integer>>read(mine + ".pieces")).containsExactly(1);
  }

  @Test
  void aParcelLeavesOnlyWhenItIsReadyAndSomebodyHasIt() {
    var shop = shop();
    UUID order = shop.inTheShop(customer(), shop.item(5, "Shirt", "Iron"));
    shop.open(order, 5).ok();
    assertThat(shop.handOut(order, 140).refused(400).text("$.detail")).contains("not ready");
    assertThat(parcel(order).<List<String>>read("$[*].orderId")).doesNotContain(order.toString());
    shop.pack(order);
    db.update("update stops set state = 'open', delivery_man_id = null where id = ?", shop.wayBack(order));
    db.update("update orders set status = 'ready' where id = ?", order);
    assertThat(shop.handOut(order, 140).refused(400).text("$.detail")).contains("No delivery man");
    shop.give(shop.wayBack(order), shop.delivery()).ok();
    shop.handOut(order, 140).ok();
    // What the packer reads is only what he needs
    assertThat(parcel(order).text()).doesNotContain("House 7", "+88017");
  }

  @Test
  void aParcelThatNobodyTookComesBackAndGoesOutAgain() {
    var shop = shop();
    UUID order = shop.packed(customer(), shop.item(1, "Shirt", "Iron"));
    var back = "/shop/orders/" + order + "/take-back";
    shop.packer().api().post(back, "bagCount", 1).refused(400); // it is still here
    shop.handOut(order, 60).ok();
    shop.shiftLead().api().post(back, "bagCount", 1).ok();
    assertThat(places(order)).containsExactly("packed");
    assertThat(shop.seenByOffice(order).text("$.status")).isEqualTo("delivery_planned");
    assertThat(db.queryForList("select direction from handovers where order_id = ? order by handed_at", String.class, order))
        .containsExactly("into_shop", "out_of_shop", "back_to_shop");
    shop.handOver(order, 60, 60, null, null).refused(400); // he does not have it any more
    shop.handOut(order, 60).ok();
    shop.handOver(order, 60, 60, null, null).ok();
  }

  @Test
  void aBagThatDoesNotComeBackIsNoticed() {
    var shop = shop();
    UUID order = shop.packed(customer(), shop.item(1, "Shirt", "Iron"));
    var back = "/shop/orders/" + order + "/take-back";
    shop.packer().api().post("/shop/orders/" + order + "/hand-out", "due", 60, "bagCount", 3).ok();
    assertThat(shop.packer().api().post(back, "bagCount", 1).refused(400).text("$.detail")).contains("3 bags", shop.delivery().name());
    shop.packer().api().post(back, "bagCount", 5, "fewer", true).refused(400);
    assertThat(shop.seenByOffice(order).text("$.status")).isEqualTo("out_for_delivery");
    shop.packer().api().post(back, "bagCount", 1, "fewer", true).ok();
    assertThat(shop.operations().api().get("/notifications").ok().text()).contains("A bag is missing: " + shop.seenByOffice(order).text("$.orderNumber"));
    // The next time what goes out counts again
    shop.packer().api().post("/shop/orders/" + order + "/hand-out", "due", 60, "bagCount", 1).ok();
    shop.packer().api().post(back, "bagCount", 1).ok();
  }

  /** "Without the full amount the parcel goes back, and the office and the owner know it." */
  @Test
  void withoutTheWholeAmountTheParcelIsNotGiven() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.packed(customer, shop.item(5, "Shirt", "Iron"));
    shop.handOut(order, 140).ok();
    assertThat(shop.handOver(order, 140, 100, null, null).refused(400).text("$.detail")).contains("BDT 40 are still due");
    shop.handOver(order, 140, 150, null, null).refused(400); // more than the amount
    shop.handOver(order, 100, 100, null, null).refused(400); // an old screen
    shop.handOver(order, 140, 100, 40, null).refused(400);   // bKash without its number
    assertThat(db.queryForObject("select count(*) from payments where order_id = ?", Integer.class, order)).isZero();

    var door = "/delivery/stops/" + shop.wayBack(order);
    shop.delivery().api().post(door + "/not-paid", "tap", Shop.tap(0)).ok();
    String number = shop.seenByOffice(order).text("$.orderNumber");
    assertThat(shop.owner().api().get("/notifications").ok().text()).contains("Not paid: " + number);
    assertThat(shop.operations().api().get("/notifications").ok().text()).contains("Not paid: " + number);
    assertThat(shop.seenBy(customer, order).text("$.missedVisits[0].state")).isEqualTo("not_paid");
    assertThat(parcel(order).<List<Boolean>>read("$[?(@.orderId=='" + order + "')].needsNewTime")).containsExactly(true);

    assertThat(shop.delivery().api().get("/delivery/stops").ok().<List<String>>read("$.back[*].orderId")).contains(order.toString());
    shop.packer().api().post("/shop/orders/" + order + "/take-back", "bagCount", 1).ok();
    assertThat(shop.delivery().api().get("/delivery/stops").ok().<List<String>>read("$.back[*].orderId")).doesNotContain(order.toString());
    assertThat(shop.handOut(order, 140).refused(400).text("$.detail")).contains("not chosen a new time");
    customer.api().patch("/orders/" + order + "/reschedule", "delivery", Api.fields("day", Shop.day(7), "windowId", 3, "cost", 0)).ok();
    shop.handOut(order, 140).ok();
    String transaction = number();
    shop.handOver(order, 140, 100, 40, transaction).ok(); // a part in cash, the rest with bKash
    var money = shop.seenBy(customer, order);
    assertThat(money.money("$.money.paid")).isEqualByComparingTo("140");
    assertThat(money.money("$.money.notChecked")).isEqualByComparingTo("40");
  }

  @Test
  void onlyTheOwnerLetsACustomerPayLater() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.packed(customer, shop.item(5, "Shirt", "Iron"));
    var path = "/admin/orders/" + order + "/pay-later";
    shop.operations().api().put(path, "allowed", true, "reason", "Known for years").refused(403);
    shop.owner().api().put(path, "allowed", true).refused(400); // needs a reason
    assertThat(shop.owner().api().put(path, "allowed", true, "reason", "Known for years").ok().text("$.payLater")).isEqualTo("Known for years");
    assertThat(shop.seenBy(customer, order).text("$.payLater")).isNull();
    shop.handOut(order, 140).ok();
    assertThat(shop.delivery().api().get("/delivery/stops/" + shop.wayBack(order)).ok().<Boolean>read("$.payLater")).isTrue();
    shop.handOver(order, 140, 40, null, null).ok();
    assertThat(shop.seenBy(customer, order).money("$.money.due")).isEqualByComparingTo("100");

    db.update("update orders set delivered_at = delivered_at - interval '49 hours' where id = ?", order);
    closing.run();
    assertThat(shop.seenBy(customer, order).text("$.status")).isEqualTo("delivered"); // not before it is paid
    shop.accounts().api().post("/payments/orders/" + order, "method", "cash", "amount", 100, "paidBy", "Mina").ok();
    closing.run();
    assertThat(shop.seenBy(customer, order).text("$.status")).isEqualTo("closed");
  }

  /** Only the office's look into the list of bKash makes a number to money. */
  @Test
  void anOrderStaysOpenUntilItsBkashNumberIsFound() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.packed(customer, shop.item(5, "Shirt", "Iron"));
    shop.handOut(order, 140).ok();
    shop.handOver(order, 140, 0, 140, "OPEN123456").ok();
    db.update("update orders set delivered_at = delivered_at - interval '49 hours' where id = ?", order);
    assertThat(money.findReadyToClose()).doesNotContain(order); // the database would refuse it as well
    closing.run();
    assertThat(shop.seenBy(customer, order).text("$.status")).isEqualTo("delivered");

    UUID payment = db.queryForObject("select id from payments where order_id = ?", UUID.class, order);
    shop.accounts().api().put("/payments/" + payment + "/verify").ok();
    closing.run();
    assertThat(shop.seenBy(customer, order).text("$.status")).isEqualTo("closed");
  }

  /** Five were counted at the door, four in the shop. The fifth is not asked for before it is found. */
  @Test
  void aMissingShirtIsNotAskedForAtTheDoor() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.inTheShop(customer, shop.item(5, "Shirt", "Iron"));
    shop.open(order, 4).ok();
    shop.pack(order);
    var money = shop.seenBy(customer, order);
    assertThat(money.money("$.money.due")).isEqualByComparingTo("140");
    assertThat(money.money("$.money.dueNow")).isEqualByComparingTo("120");
    shop.handOut(order, 120).ok();
    shop.handOver(order, 120, 120, null, null).ok();
    assertThat(places(order)).contains("with_customer").hasSize(2);
    db.update("update orders set delivered_at = delivered_at - interval '49 hours' where id = ?", order);
    closing.run();
    assertThat(shop.seenBy(customer, order).text("$.status")).isEqualTo("delivered"); // somebody has to answer for it
  }

  @Test
  void theSameTapTakesTheMoneyOnce() throws Exception {
    var shop = shop();
    UUID order = shop.packed(customer(), shop.item(1, "Shirt", "Iron"));
    shop.handOut(order, 60).ok();
    var phone = shop.delivery().api();
    phone.get("/auth/csrf").ok();
    var path = "/delivery/stops/" + shop.wayBack(order) + "/handover";
    var body = Api.fields("tap", Shop.tap(0), "due", 60, "cash", 60, "receivedBy", "Mina");
    var pool = Executors.newFixedThreadPool(3);
    for (var answer : pool.invokeAll(List.of(phone.copy(), phone.copy(), phone.copy()).stream().<Callable<Answer>>map(api -> () -> api.post(path, body)).toList())) {
      assertThat(answer.get().ok().text("$.stop.state")).isEqualTo("done");
    }
    pool.shutdown();
    assertThat(db.queryForObject("select count(*) from payments where order_id = ?", Integer.class, order)).isEqualTo(1);
    shop.otherDelivery().api().post(path, body).refused(404);
  }

  @Autowired
  private OrderClosing closing;

  @Autowired
  private OrderMoneyRepository money;

  private Answer parcel(UUID order) {
    return shop().packer().api().get("/shop/parcels").ok();
  }

  private List<String> places(UUID order) {
    return db.queryForList("select distinct place from piece_places where order_id = ?", String.class, order);
  }

  private static String number() {
    return "T7" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
  }
}
