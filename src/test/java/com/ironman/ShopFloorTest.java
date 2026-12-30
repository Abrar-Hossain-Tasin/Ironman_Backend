package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.model.UserRole;
import com.ironman.support.Api;
import com.ironman.support.Shop;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The way of the clothes through the shop: the second count, the board, the ironer and the final check. */
class ShopFloorTest extends ApiTest {

  /** The example of the plan: the two parts get ready one after the other, and the slower one gives the order its status. */
  @Test
  void aSuitAndFourShirtsGetReadyOneAfterTheOther() {
    var shop = shop();
    var imran = customer();
    UUID order = shop.inTheShop(imran, shop.item(1, "Suit (coat and trousers)", "Dry Clean", "hanger", null), shop.item(2, "Shirt", "Wash+Iron", "hanger", null),
        shop.item(2, "Shirt", "Wash+Iron", "fold", null));
    shop.open(order, 1, 2, 2).ok();
    UUID shirts = shop.part(order, "laundry");
    UUID suit = shop.part(order, "dry_cleaning");
    assertThat(status(shop, order)).isEqualTo("sorted");

    shop.next(shirts, "sorted").ok();
    assertThat(status(shop, order)).isEqualTo("sorted"); // the suit still lies there
    shop.next(shirts, "cleaning").ok();
    shop.next(suit, "sorted").ok();
    assertThat(status(shop, order)).isEqualTo("cleaning");
    assertThat(places(order)).containsExactlyInAnyOrder("1 cleaning null", "4 ironing " + shop.ironer().name());

    var list = shop.ironer().api().get("/shop/my-work").ok();
    assertThat(list.<List<String>>read("$[?(@.orderId=='" + order + "')].parts[?(@.kind=='laundry')].lines[*].finish")).containsExactly("hanger", "fold");
    shop.ironer().api().post("/shop/parts/" + shirts + "/ironed").ok();
    shop.ironer().api().post("/shop/parts/" + shirts + "/ironed").ok(); // a second tap
    shop.ready(shirts).ok();
    assertThat(status(shop, order)).isEqualTo("cleaning"); // the shirts wait for the suit
    assertThat(shop.seenBy(imran, order).<List<String>>read("$.parts[?(@.kind=='laundry')].step")).containsExactly("ready");

    shop.next(suit, "cleaning").ok();
    shop.next(suit, "ironing").ok(); // the shift lead taps for an ironer without a phone
    assertThat(status(shop, order)).isEqualTo("final_check");
    shop.ready(suit).ok();
    assertThat(status(shop, order)).isEqualTo("delivery_planned"); // ready, and Sohel has the way back
    assertThat(places(order)).containsExactly("5 packed null");
    assertThat(shop.operations().api().get("/notifications").ok().text()).contains("Ready: " + shop.seenByOffice(order).text("$.orderNumber"));
    assertThat(imran.api().get("/orders/" + order + "/tracking").ok().<List<String>>read("$[?(@.part != null)].status"))
        .containsExactly("cleaning", "ironing", "cleaning", "final_check", "ready", "ironing", "final_check", "ready");
    assertThat(imran.api().get("/orders/" + order + "/tracking").ok().<List<String>>read("$[?(@.part == null)].status"))
        .containsExactly("booked", "pickup_planned", "picked_up", "in_shop", "sorted", "ready", "delivery_planned");
  }

  /** Who irons it, the shift lead decides. */
  @Test
  void aWasherWithAScreenMarksTheWashing() {
    var shop = shop();
    var washer = staff(UserRole.washer).api();
    UUID order = shop.inTheShop(customer(), shop.item(1, "Suit (coat and trousers)", "Dry Clean"), shop.item(2, "Shirt", "Wash+Iron"));
    UUID washOnly = shop.inTheShop(customer(), shop.item(2, "Shirt", "Wash"));
    UUID ironOnly = shop.inTheShop(customer(), shop.item(1, "Shirt", "Iron"));
    assertThat(toWash(washer)).doesNotContain(order.toString()); // the bag is still closed
    shop.open(order, 1, 2).ok();
    shop.open(washOnly, 2).ok();
    shop.open(ironOnly, 1).ok();
    assertThat(toWash(washer)).contains(order.toString(), washOnly.toString()).doesNotContain(ironOnly.toString());

    UUID shirts = shop.part(order, "laundry");
    washer.post("/shop/parts/" + shop.part(order, "dry_cleaning") + "/wash").refused(404);
    washer.post("/shop/parts/" + shirts + "/next", "from", "sorted").refused(403);
    washer.post("/shop/parts/" + shirts + "/wash").ok();
    washer.post("/shop/parts/" + shirts + "/wash").ok(); // a second tap
    assertThat(places(order)).containsExactlyInAnyOrder("1 sorted null", "2 cleaning null");
    washer.post("/shop/parts/" + shirts + "/washed").ok();
    washer.post("/shop/parts/" + shirts + "/washed").ok();
    assertThat(toWash(washer)).doesNotContain(order.toString());
    assertThat(washedAt(shop, order)).doesNotContainNull();
    shop.next(shirts, "cleaning").ok();
    assertThat(places(order)).containsExactlyInAnyOrder("1 sorted null", "2 ironing " + shop.ironer().name());
    assertThat(washedAt(shop, order)).containsOnlyNulls();

    UUID wash = shop.part(washOnly, "laundry");
    washer.post("/shop/parts/" + wash + "/wash").ok();
    assertThat(washer.post("/shop/parts/" + wash + "/washed").ok().text("$.parts[0].step")).isEqualTo("final_check");
  }

  /** The shift lead can do it on the board, and the stain expert on the own list. */
  @Test
  void theStainExpertMarksTheDryCleaning() {
    var shop = shop();
    var expert = shop.stainExpert().api();
    UUID order = shop.inTheShop(customer(), shop.item(1, "Suit (coat and trousers)", "Dry Clean"), shop.item(2, "Shirt", "Wash+Iron"));
    shop.open(order, 1, 2).ok();
    UUID suit = shop.part(order, "dry_cleaning");
    expert.post("/shop/parts/" + suit + "/cleaned").refused(400); // not begun
    expert.post("/shop/parts/" + shop.part(order, "laundry") + "/cleaned").refused(404); // the washer's
    shop.next(suit, "sorted").ok();
    staff(UserRole.washer).api().post("/shop/parts/" + suit + "/cleaned").refused(403);

    expert.post("/shop/parts/" + suit + "/cleaned").ok();
    expert.post("/shop/parts/" + suit + "/cleaned").ok(); // a second tap
    String cleanedAt = "$.parts[?(@.kind=='dry_cleaning')].washedAt";
    assertThat(shop.seenOnBoard(order).<List<String>>read(cleanedAt)).doesNotContainNull();
    assertThat(justDone(expert, "stains")).contains(suit.toString());
    assertThat(justDone(staff(UserRole.washer).api(), "washing")).doesNotContain(suit.toString());
    expert.post("/shop/parts/" + suit + "/cleaned/undo").ok();
    assertThat(shop.seenOnBoard(order).<List<String>>read(cleanedAt)).containsOnlyNulls();
    expert.post("/shop/parts/" + suit + "/cleaned/undo").refused(400);

    expert.post("/shop/parts/" + suit + "/cleaned").ok();
    shop.next(suit, "cleaning").ok(); // the shift lead chooses the ironer
    assertThat(places(order)).contains("1 ironing " + shop.ironer().name());
    assertThat(justDone(expert, "stains")).doesNotContain(suit.toString());
    expert.post("/shop/parts/" + suit + "/cleaned/undo").refused(400);
  }

  /** T24: the bag still lies on the motorbike. */
  @Test
  void aBagThatWasTakenInByMistakeGoesBackToTheDeliveryMan() {
    var shop = shop();
    var lead = shop.shiftLead().api();
    UUID order = shop.inTheShop(customer(), shop.item(2, "Shirt", "Iron"));
    var collected = db.queryForObject("select picked_up_at from orders where id = ?", java.sql.Timestamp.class, order);
    String mine = "$[?(@.id=='" + order + "')].bag";
    assertThat(lead.get("/shop/bags/just-received").ok().<List<String>>read(mine)).hasSize(1);
    var other = staff(UserRole.shift_lead).api();
    assertThat(other.get("/shop/bags/just-received").ok().<List<String>>read(mine)).isEmpty();
    other.post("/shop/orders/" + order + "/received/undo").refused(400); // not that person's tap

    lead.post("/shop/orders/" + order + "/received/undo").ok();
    lead.post("/shop/orders/" + order + "/received/undo").refused(400); // a second tap
    assertThat(status(shop, order)).isEqualTo("picked_up");
    assertThat(places(order)).containsExactly("2 with_delivery_man_to_shop " + shop.delivery().name());
    assertThat(db.queryForObject("select picked_up_at from orders where id = ?", java.sql.Timestamp.class, order)).isEqualTo(collected);
    assertThat(shop.delivery().api().get("/notifications").ok().text()).contains("is not in the shop yet");

    shop.receive(order).ok();
    assertThat(db.queryForObject("select count(*) from handovers where order_id = ? and struck_at is null", Integer.class, order)).isEqualTo(1);
    shop.open(order, 2).ok();
    lead.post("/shop/orders/" + order + "/received/undo").refused(400); // it is open
    assertThat(lead.get("/shop/bags/just-received").ok().<List<String>>read(mine)).isEmpty();
  }

  @Test
  void aWrongTapIsTakenBackUntilThePackerBegins() {
    var shop = shop();
    var washer = staff(UserRole.washer).api();
    var ironer = shop.ironer().api();
    UUID order = shop.inTheShop(customer(), shop.item(2, "Shirt", "Wash+Iron"));
    shop.open(order, 2).ok();
    UUID part = shop.part(order, "laundry");
    washer.post("/shop/parts/" + part + "/wash").ok();
    washer.post("/shop/parts/" + part + "/washed/undo").ok(); // the wrong order was put in
    assertThat(status(shop, order)).isEqualTo("sorted");
    assertThat(justDone(washer, "washing")).doesNotContain(part.toString());
    washer.post("/shop/parts/" + part + "/wash").ok();
    assertThat(justDone(washer, "washing")).contains(part.toString());
    var colleague = staff(UserRole.washer).api();
    assertThat(justDone(colleague, "washing")).doesNotContain(part.toString()); // everybody sees only the own taps
    washer.post("/shop/parts/" + part + "/washed").ok();
    assertThat(justDone(washer, "washing")).contains(part.toString()); // also after the page was opened again
    assertThat(washer.get("/shop/washing/just-done").ok().<List<String>>read("$[?(@.partId == '" + part + "')].clothes[*].clothing")).containsExactly("Shirt");
    assertThat(justDone(colleague, "washing")).doesNotContain(part.toString());
    washer.post("/shop/parts/" + part + "/washed/undo").ok();
    assertThat(toWash(washer)).contains(order.toString());
    assertThat(washedAt(shop, order)).containsOnlyNulls();
    washer.post("/shop/parts/" + part + "/washed").ok();
    shop.next(part, "cleaning").ok();

    ironer.post("/shop/parts/" + part + "/ironed/undo").refused(400);
    ironer.post("/shop/parts/" + part + "/ironed").ok();
    assertThat(justDone(ironer, "my-work")).contains(part.toString());
    assertThat(justDone(staff(UserRole.ironer).api(), "my-work")).doesNotContain(part.toString());
    staff(UserRole.ironer).api().post("/shop/parts/" + part + "/ironed/undo").refused(404); // not his
    ironer.post("/shop/parts/" + part + "/ironed/undo").ok();
    assertThat(status(shop, order)).isEqualTo("ironing");
    ironer.post("/shop/parts/" + part + "/ironed").ok();
    shop.shiftLead().api().post("/shop/parts/" + part + "/back", "from", "final_check").ok();
    shop.next(part, "ironing").ok();
    assertThat(justDone(ironer, "my-work")).doesNotContain(part.toString()); // that was the shift lead
    ironer.post("/shop/parts/" + part + "/ironed/undo").refused(400);
    shop.check(shop.packer(), part, false, 1).ok(); // one shirt lies at the packer already
    ironer.post("/shop/parts/" + part + "/ironed/undo").refused(400);
    assertThat(justDone(ironer, "my-work")).doesNotContain(part.toString());

    UUID washOnly = shop.inTheShop(customer(), shop.item(1, "Shirt", "Wash"));
    shop.open(washOnly, 1).ok();
    UUID wash = shop.part(washOnly, "laundry");
    washer.post("/shop/parts/" + wash + "/wash").ok();
    washer.post("/shop/parts/" + wash + "/washed").ok(); // to the packer at once
    assertThat(justDone(washer, "washing")).contains(wash.toString());
    db.update("update order_parts set step_since = now() - interval '11 minutes' where id = ?", wash);
    washer.post("/shop/parts/" + wash + "/washed/undo").refused(400); // too late, now the shift lead decides
    assertThat(justDone(washer, "washing")).doesNotContain(wash.toString());
  }

  /** The washing goes to one ironer, the dry cleaning to another. Neither sees what the other has to do. */
  @Test
  void anIronerSeesOnlyTheOwnPart() {
    var shop = shop();
    var babu = staff(UserRole.ironer);
    UUID order = shop.inTheShop(customer(), shop.item(1, "Suit (coat and trousers)", "Dry Clean"), shop.item(2, "Shirt", "Iron"));
    shop.open(order, 1, 2).ok();
    UUID suit = shop.part(order, "dry_cleaning");
    shop.next(shop.part(order, "laundry"), "sorted").ok();
    shop.next(suit, "sorted").ok();
    shop.shiftLead().api().post("/shop/parts/" + suit + "/next", "from", "cleaning", "ironerId", babu.id()).ok();
    assertThat(shop.ironer().api().get("/shop/my-work").ok().<List<String>>read("$[?(@.orderId=='" + order + "')].parts[*].kind")).containsExactly("laundry");
    assertThat(babu.api().get("/shop/my-work").ok().<List<String>>read("$[?(@.orderId=='" + order + "')].parts[*].kind")).containsExactly("dry_cleaning");
  }

  private static List<String> justDone(Api worker, String list) {
    return worker.get("/shop/" + list + "/just-done").ok().read("$[*].partId");
  }

  @Test
  void theLastDigitsFindAnOrder() {
    var shop = shop();
    UUID order = shop.inTheShop(customer(), shop.item(1, "Shirt", "Iron"));
    String number = shop.seenByOffice(order).text("$.orderNumber");
    String digits = String.valueOf(Integer.parseInt(number.substring(number.lastIndexOf('-') + 1)));
    var ironer = shop.ironer().api();
    assertThat(ironer.get("/shop/orders?number=" + digits).ok().<List<String>>read("$[*].orderId")).contains(order.toString());
    assertThat(ironer.get("/shop/orders?number=" + number).ok().<List<String>>read("$[*].status")).containsExactly("in_shop");
    assertThat(ironer.get("/shop/orders?number=" + number).ok().text()).doesNotContain("House 7", "+88017");
    ironer.get("/shop/orders?number=abc").refused(400);
  }

  /** "Where is this order?" names every place, and who has the clothes there. Not only the ironer. */
  @Test
  void whoAsksForAnOrderHearsWhoHasIt() {
    var shop = shop();
    UUID order = shop.inTheShop(customer(), shop.item(1, "Suit (coat and trousers)", "Dry Clean"), shop.item(2, "Shirt", "Wash+Iron"));
    String number = shop.seenByOffice(order).text("$.orderNumber");
    var packer = shop.packer().api();
    assertThat(whoHasIt(packer, number)).containsExactly("not_opened null 3");
    shop.open(order, 1, 2).ok();
    UUID shirts = shop.part(order, "laundry");
    shop.next(shirts, "sorted").ok();
    shop.next(shirts, "cleaning").ok();
    assertThat(whoHasIt(packer, number)).containsExactlyInAnyOrder("sorted null 1", "ironing " + shop.ironer().name() + " 2");
    assertThat(packer.get("/shop/orders?number=" + number).ok().<List<String>>read("$[0].ironers")).containsExactly(shop.ironer().name()); // the app of before reads it

    UUID back = shop.packed(customer(), shop.item(1, "Shirt", "Iron"));
    String backNumber = shop.seenByOffice(back).text("$.orderNumber");
    assertThat(whoHasIt(packer, backNumber)).containsExactly("packed null 1");
    shop.handOut(back, 60).ok();
    assertThat(whoHasIt(packer, backNumber)).containsExactly("with_delivery_man_back " + shop.delivery().name() + " 1");
    shop.handOver(back, 60, 60, null, null).ok();
    assertThat(whoHasIt(packer, backNumber)).isEmpty();
  }

  private static List<String> whoHasIt(Api who, String number) {
    return who.get("/shop/orders?number=" + number).ok().<List<Map<String, Object>>>read("$[0].places[*]").stream()
        .map(at -> at.get("place") + " " + at.get("person") + " " + at.get("pieces")).toList();
  }

  /** U4: "Which order is in bag B12?" On the bag stands only its own number. */
  @Test
  void theNumberOnTheBagFindsTheOrder() {
    var shop = shop();
    UUID order = shop.inTheShop(customer(), shop.item(1, "Shirt", "Iron"));
    String bag = shop.seenByOffice(order).text("$.bagNumber");
    var washer = staff(UserRole.washer).api();
    for (String typed : List.of(bag, bag.toLowerCase(), "%20" + bag.charAt(0) + "%20" + bag.substring(1))) {
      assertThat(washer.get("/shop/orders?number=" + typed).ok().<List<String>>read("$[*].orderId")).containsExactly(order.toString());
    }
    washer.get("/shop/orders?number=ZZ999").refused(404);
  }

  /** U17: back from the ironing, but it was washed already. */
  @Test
  void whatComesBackFromTheIroningIsNotWashedTwice() {
    var shop = shop();
    var washer = staff(UserRole.washer).api();
    UUID order = shop.inTheShop(customer(), shop.item(1, "Shirt", "Wash+Iron"));
    shop.open(order, 1).ok();
    UUID part = shop.part(order, "laundry");
    washer.post("/shop/parts/" + part + "/wash").ok();
    washer.post("/shop/parts/" + part + "/washed").ok();
    shop.next(part, "cleaning").ok();
    shop.shiftLead().api().post("/shop/parts/" + part + "/back", "from", "ironing").ok();
    assertThat(status(shop, order)).isEqualTo("cleaning");
    assertThat(toWash(washer)).doesNotContain(order.toString());
    assertThat(washedAt(shop, order)).doesNotContainNull();
    shop.next(part, "cleaning").ok();
    // One more step back, and it is really to be washed again
    shop.shiftLead().api().post("/shop/parts/" + part + "/back", "from", "ironing").ok();
    shop.shiftLead().api().post("/shop/parts/" + part + "/back", "from", "cleaning").ok();
    shop.next(part, "sorted").ok();
    assertThat(toWash(washer)).contains(order.toString());
  }

  private static List<String> toWash(Api washer) {
    return washer.get("/shop/washing").ok().read("$[*].orderId");
  }

  private static List<String> washedAt(Shop shop, UUID order) {
    return shop.seenOnBoard(order).read("$.parts[?(@.kind=='laundry')].washedAt");
  }

  @Test
  void shirtsThatAreOnlyIronedAreNotWashedAndWashedOnesAreNotIroned() {
    var shop = shop();
    UUID iron = shop.inTheShop(customer(), shop.item(5, "Shirt", "Iron"));
    shop.open(iron, 5).ok();
    assertThat(shop.next(shop.part(iron, "laundry"), "sorted").ok().text("$.parts[0].step")).isEqualTo("ironing");
    UUID wash = shop.inTheShop(customer(), shop.item(2, "Shirt", "Wash"));
    shop.open(wash, 2).ok();
    UUID part = shop.part(wash, "laundry");
    assertThat(shop.next(part, "sorted").ok().text("$.parts[0].step")).isEqualTo("cleaning");
    assertThat(shop.next(part, "cleaning").ok().text("$.parts[0].step")).isEqualTo("final_check");
    // One part only: the customer reads about the order, not about a part
    assertThat(shop.operations().api().get("/orders/" + wash + "/tracking").ok().<List<String>>read("$[?(@.part != null)].status")).isEmpty();
  }

  /** One order with a shirt that is only ironed and towels that are only washed: each card says which clothes are not for it, and the ironer is told the right number. */
  @Test
  void whatIsNotWashedOrNotIronedIsMarkedAndNotCounted() {
    var shop = shop();
    UUID order = shop.inTheShop(customer(), shop.item(1, "Shirt", "Iron"), shop.item(2, "Shirt", "Wash"), shop.item(3, "Shirt", "Wash+Iron"));
    shop.open(order, 1, 2, 3).ok();
    UUID part = shop.part(order, "laundry");
    String line = "$[?(@.orderId=='" + order + "')].parts[*].lines[?(@.service=='%s')].%s";
    var washing = staff(UserRole.washer).api().get("/shop/washing").ok();
    assertThat(washing.<List<Boolean>>read(line.formatted("Iron", "cleaned"))).containsExactly(false);
    assertThat(washing.<List<Boolean>>read(line.formatted("Wash+Iron", "cleaned"))).containsExactly(true);
    shop.next(part, "sorted").ok();
    var ironer = staff(UserRole.ironer); // the ironer of the shop has work from other tests at the same time
    shop.shiftLead().api().post("/shop/parts/" + part + "/next", "from", "cleaning", "ironerId", ironer.id()).ok();
    var ironing = ironer.api().get("/shop/my-work").ok();
    assertThat(ironing.<List<Boolean>>read(line.formatted("Wash", "ironed"))).containsExactly(false);
    assertThat(ironing.<List<Boolean>>read(line.formatted("Iron", "ironed"))).containsExactly(true);
    assertThat(ironer.api().get("/notifications").ok().text()).contains("4 pieces to iron.").doesNotContain("6 pieces to iron.");
    assertThat(shop.shiftLead().api().get("/shop/board").ok().<List<Integer>>read("$.ironers[?(@.id=='" + ironer.id() + "')].pieces")).containsExactly(4);
  }

  @Test
  void aTapCountsOnceAndAWrongOneCanBeTakenBack() {
    var shop = shop();
    var lead = shop.shiftLead().api();
    UUID order = shop.inTheShop(customer(), shop.item(2, "Shirt", "Wash+Iron"));
    UUID part = shop.part(order, "laundry");
    shop.next(part, "waiting").refused(400); // first the count
    shop.open(order, 2).ok();
    shop.open(order, 2).refused(400);
    shop.next(part, "sorted").ok();
    shop.next(part, "sorted").refused(400); // the second tap
    lead.post("/shop/parts/" + part + "/next", "from", "cleaning").refused(400); // who irons it?
    lead.post("/shop/parts/" + part + "/next", "from", "cleaning", "ironerId", shop.packer().id()).refused(400);
    shop.next(part, "cleaning").ok();
    shop.next(part, "ironing").ok();
    shop.next(part, "final_check").refused(400); // only the packer
    shop.check(shop.packer(), part, false, 1).ok();
    assertThat(lead.post("/shop/parts/" + part + "/back", "from", "final_check").ok().text("$.parts[0].step")).isEqualTo("ironing");
    assertThat(db.queryForObject("select count(*) from pieces where order_id = ? and arrived_at is not null", Integer.class, order)).isZero();
    lead.post("/shop/parts/" + part + "/back", "from", "ironing").ok();
    assertThat(lead.post("/shop/parts/" + part + "/back", "from", "cleaning").ok().text("$.parts[0].step")).isEqualTo("sorted");
    lead.post("/shop/parts/" + part + "/back", "from", "sorted").refused(400);
    assertThat(status(shop, order)).isEqualTo("sorted");
  }

  /** ST-07: with four of five shirts, "ready" cannot be chosen. */
  @Test
  void withFourOfFiveShirtsNothingIsReady() {
    var shop = shop();
    UUID order = shop.inTheShop(customer(), shop.item(5, "Shirt", "Iron"));
    shop.open(order, 5).ok();
    UUID part = shop.part(order, "laundry");
    shop.next(part, "sorted").ok();
    shop.next(part, "ironing").ok();
    assertThat(shop.check(shop.packer(), part, true, 1).refused(400).text()).contains("4 of 5");
    shop.check(shop.packer(), part, false, 1).ok();
    var checks = shop.shiftLead().api().get("/shop/checks").ok(); // everybody sees that one has not arrived
    assertThat(checks.<List<Boolean>>read("$[?(@.orderId=='" + order + "')].parts[*].lines[*].pieces[*].arrived")).containsOnlyOnce(false);

    // The fifth one does not turn up: the office hears it, and the four go on
    String gone = checks.<List<String>>read("$[?(@.orderId=='" + order + "')].parts[*].lines[*].pieces[?(@.arrived==false)].id").get(0);
    shop.packer().api().post("/shop/pieces/" + gone + "/missing").ok();
    assertThat(shop.seenByOffice(order).<Integer>read("$.items[0].inShop")).isEqualTo(4);
    assertThat(shop.seenByOffice(order).text("$.missingPieces[0].lastPerson")).isEqualTo(shop.ironer().name());
    assertThat(shop.operations().api().get("/notifications").ok().text()).contains("last with " + shop.ironer().name());
    shop.ready(part).ok();
    assertThat(status(shop, order)).isEqualTo("delivery_planned");
    // It turns up before the parcel leaves: the order is not ready any more
    shop.packer().api().post("/shop/pieces/" + gone + "/found").ok();
    assertThat(status(shop, order)).isEqualTo("final_check"); // where it was missed
    assertThat(shop.seenByOffice(order).<Integer>read("$.items[0].inShop")).isEqualTo(5);
    shop.packer().api().post("/shop/pieces/" + gone + "/found").refused(400);
  }

  /** ST-01: both numbers and both names. */
  @Test
  void aBagWithFourInsteadOfFiveShowsBothCounts() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.inTheShop(customer, shop.item(5, "Shirt", "Iron"));
    shop.open(order, 4).ok();
    var office = shop.seenByOffice(order);
    assertThat(office.text("$.count.countedBy")).isEqualTo(shop.delivery().name());
    assertThat(office.text("$.shopCount.countedBy")).isEqualTo(shop.shiftLead().name());
    assertThat(office.<Integer>read("$.items[0].counted")).isEqualTo(5);
    assertThat(office.<Integer>read("$.items[0].inShop")).isEqualTo(4);
    assertThat(office.text("$.missingPieces[0].lastPerson")).isEqualTo(shop.delivery().name());
    assertThat(office.money("$.totalAmount")).isEqualByComparingTo("140"); // it is still looked for
    assertThat(shop.seenBy(customer, order).<List<Object>>read("$.missingPieces[*].lastPerson")).containsOnlyNulls();
    var admins = shop.operations().api().get("/notifications").ok().text();
    assertThat(admins).contains("Door: 5, " + shop.delivery().name(), "Shop: 4, " + shop.shiftLead().name(), "1 × Shirt, Iron is missing");
    shop.open(shop.inTheShop(customer(), shop.item(1, "Shirt", "Iron")), 0).refused(400);
  }

  /** Two shirts more than at the door lie aside until the customer says yes. The others go on, and the two follow them. */
  @Test
  void aPieceTooMuchIsDoneOnlyAfterTheCustomersYes() {
    var shop = shop();
    var office = shop.operations().api();
    var customer = customer();
    UUID order = shop.inTheShop(customer, shop.item(5, "Shirt", "Iron"));
    shop.open(order, 7).ok();
    UUID part = shop.part(order, "laundry");
    assertThat(shop.seenBy(customer, order).money("$.totalAmount")).isEqualByComparingTo("140");
    assertThat(shop.seenByOffice(order).<Integer>read("$.waitingPieces")).isEqualTo(2);
    shop.next(part, "sorted").ok();
    shop.next(part, "ironing").ok();
    assertThat(shop.check(shop.packer(), part, true, 2).refused(400).text()).contains("5 of 7");
    var question = office.get("/admin/orders/" + order + "/extra-pieces").ok();
    assertThat(question.<Integer>read("$.lines[0].quantity")).isEqualTo(2);
    assertThat(question.money("$.total")).isEqualByComparingTo("180");
    office.post("/admin/orders/" + order + "/extra-pieces", "doThem", true, "agreedName", "Rafi", "total", 160).refused(400);
    var after = office.post("/admin/orders/" + order + "/extra-pieces", "doThem", true, "agreedName", "Rafi", "total", 180).ok();
    assertThat(after.money("$.totalAmount")).isEqualByComparingTo("180");
    assertThat(after.money("$.items[0].subtotal")).isEqualByComparingTo("140");
    assertThat(after.<Integer>read("$.items[0].pieces")).isEqualTo(7);
    office.post("/admin/orders/" + order + "/extra-pieces", "doThem", true, "agreedName", "Rafi", "total", 180).refused(400);
    assertThat(db.queryForObject("select agreed_name || ' ' || agreed_how || ' ' || agreed_total from counts where order_id = ? and kind = 'office'",
        String.class, order)).isEqualTo("Rafi call 180.00");
    var single = shop.ironer().api().get("/shop/single-pieces").ok().<List<String>>read("$[?(@.order.orderId=='" + order + "')].piece.id");
    assertThat(single).hasSize(2);
    single.forEach(id -> shop.ironer().api().post("/shop/pieces/" + id + "/done", "from", "again_ironing").ok());
    shop.ready(part).ok();

    // No: it comes back as it is and costs nothing
    UUID other = shop.inTheShop(customer(), shop.item(2, "Shirt", "Wash"));
    shop.open(other, 3).ok();
    office.post("/admin/orders/" + other + "/extra-pieces", "doThem", false, "agreedName", "Rafi", "total", 0).ok();
    UUID washed = shop.part(other, "laundry");
    shop.next(washed, "sorted").ok();
    shop.next(washed, "cleaning").ok();
    assertThat(shop.check(shop.packer(), washed, true, 1).refused(400).text()).contains("2 of 3"); // it has to be in the parcel
    shop.ready(washed).ok();
    assertThat(shop.seenByOffice(other).money("$.servicesTotal")).isEqualByComparingTo(shop.seenByOffice(other).money("$.items[0].subtotal"));
  }

  /** The delivery man wrote five, and there were four. The customer says so too, and nobody looks for the fifth any more. */
  @Test
  void theOfficeCorrectsACountWithTheYesOfTheCustomer() {
    var shop = shop();
    var office = shop.operations().api();
    var customer = customer();
    UUID order = shop.inTheShop(customer, shop.item(5, "Shirt", "Iron"));
    office.post("/admin/orders/" + order + "/never-came", "agreedName", "Rafi", "total", 140).refused(400); // the bag is still closed
    shop.open(order, 4).ok();
    assertThat(problems(order)).contains("counts_differ", "missing_piece");
    var question = office.get("/admin/orders/" + order + "/never-came").ok();
    assertThat(question.<Integer>read("$.lines[0].quantity")).isEqualTo(1);
    assertThat(question.money("$.total")).isEqualByComparingTo("120");
    office.post("/admin/orders/" + order + "/never-came", "agreedName", "Rafi", "total", 140).refused(400);
    var after = office.post("/admin/orders/" + order + "/never-came", "agreedName", "Rafi", "total", 120).ok();
    assertThat(after.money("$.totalAmount")).isEqualByComparingTo("120");
    assertThat(after.<Integer>read("$.pieces")).isEqualTo(4);
    assertThat(after.<List<Object>>read("$.missingPieces")).isEmpty();
    assertThat(problems(order)).isEmpty();
    assertThat(customer.api().get("/notifications").ok().text()).contains("New count for " + after.text("$.orderNumber"));
    office.post("/admin/orders/" + order + "/never-came", "agreedName", "Rafi", "total", 120).refused(400);
    shop.pack(order);
    shop.handOut(order, 120).ok();
    shop.handOver(order, 120, 120, null, null).ok();
  }

  private List<String> problems(UUID order) {
    return db.queryForList("select kind from order_problems where order_id = ?", String.class, order);
  }

  /** Another kind of clothes was in the bag, and one part was not handed over at all. */
  @Test
  void clothesOfAnotherKindGetALineAndAnEmptyPartHoldsNothingUp() {
    var shop = shop();
    UUID order = shop.book(customer(), shop.item(3, "Shirt", "Iron"), shop.item(1, "Suit (coat and trousers)", "Dry Clean"));
    shop.delivery().api().post("/delivery/stops/" + shop.pickup(order) + "/count", shop.count(order, 100, 3, 0)).ok();
    shop.receive(order).ok();
    List<String> items = shop.seenByOffice(order).read("$.items[*].id");
    shop.shiftLead().api().post("/shop/orders/" + order + "/pieces", "lines",
        List.of(Api.fields("itemId", items.get(0), "quantity", 3), Api.fields("itemId", items.get(1), "quantity", 0)),
        "more", List.of(shop.item(1, "Pant", "Iron"))).ok();
    assertThat(shop.seenByOffice(order).<List<String>>read("$.parts[?(@.kind=='dry_cleaning')].step")).containsExactly("ready");
    var question = shop.operations().api().get("/admin/orders/" + order + "/extra-pieces").ok();
    assertThat(question.text("$.lines[0].clothing")).isEqualTo("Pant");
    shop.operations().api().post("/admin/orders/" + order + "/extra-pieces", "doThem", true, "agreedName", "Rafi", "total", question.money("$.total")).ok();
    UUID part = shop.part(order, "laundry");
    shop.next(part, "sorted").ok();
    shop.next(part, "ironing").ok();
    shop.ready(part).ok();
    assertThat(status(shop, order)).isEqualTo("delivery_planned");
  }

  @Test
  void theShopFloorSeesNoCustomerAndTheIronerOnlyTheOwnWork() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.inTheShop(customer, shop.item(1, "Shirt", "Iron", "fold", "Old stain"));
    shop.open(order, 1).ok();
    UUID part = shop.part(order, "laundry");
    shop.next(part, "sorted").ok();
    for (var answer : List.of(shop.shiftLead().api().get("/shop/board"), shop.ironer().api().get("/shop/my-work"))) {
      assertThat(answer.ok().text()).contains("Old stain").doesNotContain(customer.phone(), customer.name(), "House 7", "unitPrice", "total");
    }
    shop.ironer().api().get("/orders/" + order).refused(403);
    shop.shiftLead().api().get("/orders/" + order).refused(403);
    var another = staff(UserRole.ironer);
    assertThat(another.api().get("/shop/my-work").ok().text()).doesNotContain(order.toString());
    another.api().post("/shop/parts/" + part + "/ironed").refused(404);
    shop.shiftLead().api().put("/shop/parts/" + part + "/ironer", "ironerId", another.id()).ok();
    assertThat(shop.ironer().api().get("/notifications").ok().text()).contains("Not yours any more");
    shop.ironer().api().post("/shop/parts/" + part + "/ironed").refused(404);
    another.api().post("/shop/parts/" + part + "/ironed").ok();
  }

  @Test
  void lateOrdersStandOnTop() {
    var shop = shop();
    UUID first = shop.inTheShop(customer(), shop.item(1, "Shirt", "Iron"));
    UUID late = shop.inTheShop(customer(), shop.item(1, "Shirt", "Iron"));
    db.update("update stops set day = current_date - 3 where order_id = ? and kind = 'delivery'", late);
    var board = shop.shiftLead().api().get("/shop/board").ok();
    assertThat(board.<List<String>>read("$.orders[?(@.late == true)].orderId")).contains(late.toString()).doesNotContain(first.toString());
    List<String> all = board.read("$.orders[*].orderId");
    assertThat(all.indexOf(late.toString())).isLessThan(all.indexOf(first.toString()));
  }

  private String status(Shop shop, UUID order) {
    return shop.seenByOffice(order).text("$.status");
  }

  /** "4 ironing Shafiq" */
  private List<String> places(UUID order) {
    return db.queryForList("select count(*) || ' ' || place || ' ' || coalesce(full_name, 'null') from piece_places left join users on users.id = person_id "
        + "where order_id = ? group by place, full_name", String.class, order);
  }
}
