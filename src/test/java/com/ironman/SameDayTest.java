package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.service.SameDayPromises;
import com.ironman.support.Api;
import com.ironman.support.Api.Answer;
import com.ironman.support.Person;
import com.ironman.support.Shop;
import com.ironman.support.Shop.Visits;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Clothes that come back on the day of the pickup, for a higher price. What the shop decides about it is tested in SettingsTest. */
class SameDayTest extends ApiTest {
  private static final AtomicInteger DAYS = new AtomicInteger();

  @Autowired
  private SameDayPromises promises;

  // ── Booking ──────────────────────────────────────────────────────────────────

  /** 5 × 20 = 100 taka to iron, 40 for the way, and half of the work on top. */
  @Test
  void theCustomerSeesTheHigherPriceAndBooksAtOnce() {
    var shop = shop();
    var customer = customer();
    var shirts = shop.item(5, "Shirt", "Iron");
    var normal = customer.api().post("/orders/quote", "items", List.of(shirts)).ok();
    assertThat(normal.money("$.total")).isEqualByComparingTo("140");
    assertThat(normal.money("$.sameDayCharge")).isEqualByComparingTo("0");
    assertThat(normal.money("$.sameDay.charge")).isEqualByComparingTo("50"); // so much more it would be
    assertThat(normal.<Integer>read("$.sameDay.hours")).isEqualTo(2);
    var quote = customer.api().post("/orders/quote", "items", List.of(shirts), "sameDay", true).ok();
    assertThat(quote.money("$.sameDayCharge")).isEqualByComparingTo("50");
    assertThat(quote.money("$.total")).isEqualByComparingTo("190");

    // Nobody pays more without having seen it
    UUID home = shop.address(customer);
    var refused = customer.api().post("/orders", "pickupAddressId", home, "deliveryAddressId", home, "pickupDay", Shop.day(2), "pickupWindowId", 1,
        "returnDay", Shop.day(2), "returnWindowId", 2, "items", List.of(shirts), "total", 140).refused(400);
    assertThat(refused.text("$.detail")).contains("BDT 190");

    var order = shop.tryToBook(customer, null, new Visits(home, Shop.day(2), 1, Shop.day(2), 2), shirts).ok();
    assertThat(order.money("$.totalAmount")).isEqualByComparingTo("190");
    assertThat(order.money("$.sameDay.charge")).isEqualByComparingTo("50");
    assertThat(order.<Integer>read("$.sameDay.hours")).isEqualTo(2);
    assertThat(order.text("$.sameDay.result")).isNull();
    assertThat(order.text("$.promisedDay")).isEqualTo(Shop.day(2));
    String number = order.text("$.orderNumber");
    assertThat(titles(shop.shiftLead())).contains("For the same day: " + number); // she plans the work
    assertThat(news(shop.operations(), "New order " + number)).contains("BDT 190", "It comes back on the same day.");
    // Whoever plans the way sees it as well
    assertThat(shop.operations().api().get("/admin/stops?day=" + Shop.day(2)).ok()
        .<List<Boolean>>read("$.stops[?(@.orderId == '" + order.id() + "')].sameDay")).containsExactly(true, true);
  }

  @Test
  void notEverythingCanComeBackOnTheSameDay() {
    var shop = shop();
    var customer = customer();
    UUID home = shop.address(customer);
    String day = Shop.day(3);
    var suit = shop.item(1, "Suit (coat and trousers)", "Dry Clean");
    var shirt = shop.item(1, "Shirt", "Iron");
    var quote = customer.api().post("/orders/quote", "items", List.of(shirt, suit), "sameDay", true).ok();
    assertThat(quote.money("$.sameDayCharge")).isEqualByComparingTo("0"); // the page says why, and shows the normal price
    assertThat(quote.text("$.sameDay.hours")).isNull();
    assertThat(quote.<List<String>>read("$.sameDay.never")).containsExactly("Dry Clean");
    assertThat(shop.tryToBook(customer, null, new Visits(home, day, 1, day, 5), shirt, suit).refused(400).text("$.detail"))
        .isEqualTo("Dry Clean never comes back on the same day. Please choose a return day from " + Shop.day(6) + " on.");

    // Washing needs four hours after the pickup, 12 to 16 o'clock. Ironing needs two
    var washed = shop.item(1, "Shirt", "Wash");
    assertThat(shop.tryToBook(customer, null, new Visits(home, day, 1, day, 2), shirt, washed).refused(400).text("$.detail"))
        .isEqualTo("The work needs 4 hours after the pickup. Please choose a later time for the return.");
    shop.tryToBook(customer, null, new Visits(home, day, 1, day, 3), shirt, washed).ok();
    shop.tryToBook(customer, null, new Visits(home, day, 1, day, 2), shirt).ok();
    shop.tryToBook(customer, null, new Visits(home, day, 2, day, 2), shirt).refused(400);
    shop.tryToBook(customer, null, new Visits(home, day, 3, day, 1), shirt).refused(400);
    // One day later is not the same day, and too early for two days of washing
    assertThat(shop.tryToBook(customer, null, new Visits(home, day, 1, Shop.day(4), 5), washed).refused(400).text("$.detail")).contains("needs 2 days", Shop.day(5));
  }

  // ── Another time ─────────────────────────────────────────────────────────────

  @Test
  void aLaterReturnDayBeforeThePickupMakesItANormalOrder() {
    var shop = shop();
    var customer = customer();
    UUID order = booked(customer, 4, 1, 2, shop.item(5, "Shirt", "Iron"));
    var later = move(customer, order, null, visit(4, 3), null).ok(); // on the same day
    assertThat(later.money("$.totalAmount")).isEqualByComparingTo("190");
    assertThat(news(customer, "New time for " + later.text("$.orderNumber"))).doesNotContain("extra price");

    var normal = move(customer, order, null, visit(5, 3), null).ok();
    assertThat(normal.money("$.totalAmount")).isEqualByComparingTo("140");
    assertThat(normal.text("$.sameDay")).isNull();
    assertThat(normal.text("$.promisedDay")).isEqualTo(Shop.day(5));
    assertThat(news(customer, "New time for " + normal.text("$.orderNumber")))
        .contains("Your clothes do not come back on the day of the pickup, so the extra price of BDT 50 is off. The total is now BDT 140.");
    // A normal order never gets dearer by a move
    assertThat(move(customer, order, visit(5, 1), null, null).refused(400).text("$.detail")).contains("needs 1 day");
    assertThat(shop.seenBy(customer, order).money("$.totalAmount")).isEqualByComparingTo("140");
  }

  @Test
  void bothVisitsMoveTogetherAndStayOnOneDay() {
    var shop = shop();
    var customer = customer();
    UUID order = booked(customer, 5, 1, 2, shop.item(5, "Shirt", "Iron"));
    assertThat(move(customer, order, visit(6, 1), null, null).refused(400).text("$.detail")).contains("needs 1 day"); // then the return would be before it
    assertThat(move(customer, order, visit(6, 3), visit(6, 4), null).refused(400).text("$.detail")).contains("needs 2 hours after the pickup");
    var moved = move(customer, order, visit(6, 2), visit(6, 4), null).ok();
    assertThat(moved.money("$.totalAmount")).isEqualByComparingTo("190");
    assertThat(moved.money("$.sameDay.charge")).isEqualByComparingTo("50");
    assertThat(moved.text("$.promisedDay")).isEqualTo(Shop.day(6));
  }

  /** Two days of washing: the next day is neither the same day nor the usual one. */
  @Test
  void aReturnBetweenTheSameDayAndTheUsualOneIsRefused() {
    var shop = shop();
    var customer = customer();
    UUID order = booked(customer, 6, 1, 3, shop.item(1, "Shirt", "Wash"));
    assertThat(move(customer, order, null, visit(7, 1), null).refused(400).text("$.detail")).contains("needs 2 days", Shop.day(8));
    assertThat(move(customer, order, null, visit(8, 1), null).ok().text("$.sameDay")).isNull();
  }

  @Test
  void anotherAddressChangesNothing() {
    var shop = shop();
    var customer = customer();
    UUID order = booked(customer, 6, 1, 2, shop.item(5, "Shirt", "Iron"));
    UUID office = shop.address(customer);
    var moved = move(customer, order, Api.fields("addressId", office), Api.fields("addressId", office), null).ok();
    assertThat(moved.money("$.totalAmount")).isEqualByComparingTo("190");
    assertThat(moved.money("$.sameDay.charge")).isEqualByComparingTo("50");
  }

  @Test
  void afterThePickupItCountsWhoWantsTheLaterDay() {
    var shop = shop();
    var customer = customer();
    UUID own = inTheShop(customer, shop.item(5, "Shirt", "Iron"));
    var stays = move(customer, own, null, visit(20, 1), null).ok();
    assertThat(stays.text("$.sameDay.result")).isEqualTo("stays");
    assertThat(stays.money("$.totalAmount")).isEqualByComparingTo("190");
    assertThat(news(customer, "New time for " + stays.text("$.orderNumber"))).contains("The extra price for the same day stays, because you wanted a later day.");

    UUID shops = inTheShop(customer, shop.item(5, "Shirt", "Iron"));
    var off = move(shop.operations(), shops, null, visit(20, 1), null).ok();
    assertThat(off.text("$.sameDay.result")).isEqualTo("off");
    assertThat(off.money("$.sameDay.charge")).isEqualByComparingTo("0");
    assertThat(off.money("$.totalAmount")).isEqualByComparingTo("140");
    assertThat(news(customer, "New time for " + off.text("$.orderNumber"))).contains("the extra price of BDT 50 is off. The total is now BDT 140.");

    // The customer has phoned
    UUID wish = inTheShop(customer, shop.item(5, "Shirt", "Iron"));
    var phoned = move(shop.operations(), wish, null, visit(20, 1), true).ok();
    assertThat(phoned.text("$.sameDay.result")).isEqualTo("stays");
    // Nobody looks at them again, whatever happens later
    aDayLater(own, shops, wish);
    promises.run();
    assertThat(shop.seenBy(customer, own).money("$.totalAmount")).isEqualByComparingTo("190");
    assertThat(shop.seenBy(customer, shops).money("$.totalAmount")).isEqualByComparingTo("140");
    assertThat(shop.seenBy(customer, wish).money("$.totalAmount")).isEqualByComparingTo("190");
  }

  /** The window of the return is over and nobody came. Then a new time is not a wish of the customer. */
  @Test
  void whoeverWasLeftWaitingDoesNotPayForIt() {
    var shop = shop();
    var customer = customer();
    UUID order = inTheShop(customer, shop.item(5, "Shirt", "Iron"));
    aDayLater(order);
    var moved = move(customer, order, null, visit(2, 1), null).ok();
    assertThat(moved.text("$.sameDay.result")).isEqualTo("off");
    assertThat(moved.money("$.totalAmount")).isEqualByComparingTo("140");
  }

  // ── At the door ──────────────────────────────────────────────────────────────

  /** Six shirts instead of five: 120 + 40 + 60 = 220. The phone can work that out without internet. */
  @Test
  void theExtraPriceFollowsTheCountAtTheDoor() {
    var shop = shop();
    var customer = customer();
    UUID order = booked(customer, 1, 1, 2, shop.item(5, "Shirt", "Iron"));
    var man = shop.delivery().api();
    var stop = "/delivery/stops/" + shop.pickup(order);
    var seen = man.get(stop).ok();
    assertThat(seen.<Boolean>read("$.sameDay")).isTrue();
    assertThat(seen.text("$.numbers.sameDay.type")).isEqualTo("percent");
    assertThat(seen.money("$.numbers.sameDay.value")).isEqualByComparingTo("50");

    // Washing is not ready two hours later. Ironing is
    var washed = new LinkedHashMap<>(shop.count(order, 220, 6));
    washed.put("more", List.of(shop.item(1, "Shirt", "Wash")));
    assertThat(man.post(stop + "/count", washed).refused(400).text("$.detail")).isEqualTo("Wash needs 4 hours, and the return is planned earlier. Please call the shop.");
    man.post(stop + "/count", shop.count(order, 180, 6)).refused(400);
    man.post(stop + "/count", shop.count(order, 220, 6)).ok();
    var after = shop.seenBy(customer, order);
    assertThat(after.money("$.totalAmount")).isEqualByComparingTo("220");
    assertThat(after.money("$.sameDay.charge")).isEqualByComparingTo("60");
    assertThat(shop.shiftLead().api().get("/shop/bags").ok().<List<Boolean>>read("$[?(@.orderId == '" + order + "')].sameDay")).containsExactly(true);
    shop.receive(order).ok();
    shop.open(order, 6).ok();
    assertThat(shop.seenOnBoard(order).<Boolean>read("$.sameDay")).isTrue();
  }

  // ── The day is over ──────────────────────────────────────────────────────────

  @Test
  void whatDoesNotComeBackInTimeCostsNothingExtra() {
    var shop = shop();
    var customer = customer();
    UUID order = inTheShop(customer, shop.item(5, "Shirt", "Iron"));
    String number = shop.seenBy(customer, order).text("$.orderNumber");
    pay(customer, order, 190);
    promises.run(); // the day has not even come
    assertThat(shop.seenBy(customer, order).text("$.sameDay.result")).isNull();

    aDayLater(order);
    promises.run();
    var after = shop.seenBy(customer, order);
    assertThat(after.text("$.sameDay.result")).isEqualTo("off");
    assertThat(after.money("$.sameDay.charge")).isEqualByComparingTo("0");
    assertThat(after.money("$.totalAmount")).isEqualByComparingTo("140");
    assertThat(after.money("$.money.due")).isEqualByComparingTo("-50");
    assertThat(news(customer, "The extra price is off: " + number)).isEqualTo("Your clothes did not come back on the day of the pickup. "
        + "That was our fault, so you do not pay the BDT 50 for it. The total is now BDT 140. You get BDT 50 back.");
    assertThat(news(shop.operations(), "Not back on the same day: " + number)).isEqualTo("The extra price of BDT 50 is off.");
    assertThat(news(shop.accounts(), "Money to give back: " + number)).contains("BDT 50 too much was paid.");
    assertThat(problems(order)).contains("money_to_give_back");
    var history = db.queryForMap("select * from change_log where order_id = ? and what = 'same_day'", order);
    assertThat(history).containsEntry("old_value", "BDT 50").containsEntry("new_value", "off").containsEntry("changed_by", null);

    promises.run(); // once is enough
    assertThat(titles(customer).stream().filter(title -> title.startsWith("The extra price is off"))).hasSize(1);
  }

  @Test
  void whatCameBackInTimeStaysAsItIs() {
    var shop = shop();
    var customer = customer();
    UUID order = inTheShop(customer, shop.item(5, "Shirt", "Iron"));
    shop.open(order, 5).ok();
    shop.pack(order);
    shop.handOut(order, 190).ok();
    shop.handOver(order, 190, 190, null, null).ok();
    aDayLater(order);
    promises.run();
    var after = shop.seenBy(customer, order);
    assertThat(after.text("$.sameDay.result")).isEqualTo("stays");
    assertThat(after.money("$.totalAmount")).isEqualByComparingTo("190");
    assertThat(titles(customer)).noneMatch(title -> title.startsWith("The extra price is off"));
  }

  /** He stood at the door in time, and nobody was there. */
  @Test
  void whoWasNotAtHomePaysTheExtraPriceAllTheSame() {
    var shop = shop();
    var customer = customer();
    UUID order = inTheShop(customer, shop.item(5, "Shirt", "Iron"));
    aDayLater(order);
    nobodyWasHome(order, false);
    promises.run();
    assertThat(shop.seenBy(customer, order).text("$.sameDay.result")).isEqualTo("stays");

    // Outside the time that was promised it is our fault
    UUID tooLate = inTheShop(customer, shop.item(5, "Shirt", "Iron"));
    aDayLater(tooLate);
    nobodyWasHome(tooLate, true);
    promises.run();
    assertThat(shop.seenBy(customer, tooLate).money("$.totalAmount")).isEqualByComparingTo("140");
  }

  /** One shirt follows later, so the promise was not kept. */
  @Test
  void onlyEverythingTogetherIsTheSameDay() {
    var shop = shop();
    var customer = customer();
    UUID order = inTheShop(customer, shop.item(5, "Shirt", "Iron"));
    shop.open(order, 4).ok(); // the fifth is missing
    shop.pack(order);
    shop.handOut(order, 170).ok();
    shop.handOver(order, 170, 170, null, null).ok();
    aDayLater(order);
    promises.run();
    var after = shop.seenBy(customer, order);
    assertThat(after.text("$.sameDay.result")).isEqualTo("off");
    assertThat(after.money("$.totalAmount")).isEqualByComparingTo("140");
  }

  // ── Less work than was booked ────────────────────────────────────────────────

  /** Two of five are finished: 40 + 40 + 20 = 100. */
  @Test
  void whoCancelsAfterThePickupPaysTheExtraOnlyForWhatIsFinished() {
    var shop = shop();
    var customer = customer();
    UUID order = inTheShop(customer, shop.item(5, "Shirt", "Iron"));
    shop.open(order, 5).ok();
    shop.next(shop.part(order, "laundry"), "sorted").ok();
    shop.operations().api().post("/admin/orders/" + order + "/stop", "text", "He travels today").ok();
    shop.shiftLead().api().post("/shop/orders/" + order + "/finished", "lines",
        List.of(Api.fields("itemId", shop.seenByOffice(order).text("$.items[0].id"), "finished", 2, "washed", 0))).ok();
    var cost = shop.seenBy(customer, order);
    assertThat(cost.money("$.stopped.sameDay")).isEqualByComparingTo("20");
    assertThat(cost.money("$.stopped.total")).isEqualByComparingTo("100");
    var agreed = customer.api().post("/orders/" + order + "/stop-answer", "yes", true, "total", 100).ok();
    assertThat(agreed.money("$.totalAmount")).isEqualByComparingTo("100");
    assertThat(agreed.text("$.sameDay.result")).isEqualTo("stays");
    aDayLater(order);
    promises.run();
    assertThat(shop.seenBy(customer, order).money("$.totalAmount")).isEqualByComparingTo("100");
  }

  /** Four of five: 80 + 40 + 40 = 160. The receipt says what the extra price is for. */
  @Test
  void aRefusedPieceTakesItsShareOfTheExtraPriceAlong() throws IOException {
    var shop = shop();
    var customer = customer();
    UUID order = inTheShop(customer, shop.item(5, "Shirt", "Iron"));
    shop.open(order, 5).ok();
    List<String> shirts = shop.shiftLead().api().get("/shop/board").ok().read("$.orders[?(@.orderId=='" + order + "')].parts[*].lines[*].pieces[*].id");
    String shirt = shirts.get(0);
    shop.stainExpert().api().upload("/shop/pieces/" + shirt + "/photos", photo(), Instant.now()).ok();
    shop.stainExpert().api().post("/shop/pieces/" + shirt + "/refuse", "text", "It falls apart").ok();
    var seen = shop.seenBy(customer, order);
    assertThat(seen.money("$.sameDay.charge")).isEqualByComparingTo("40");
    assertThat(seen.money("$.totalAmount")).isEqualByComparingTo("160");

    shop.pack(order);
    shop.handOut(order, 160).ok();
    shop.handOver(order, 160, 160, null, null).ok();
    var receipt = new PdfTextExtractor(new PdfReader(customer.api().get("/orders/" + order + "/receipt").ok().body())).getTextFromPage(1);
    assertThat(receipt).containsPattern("Back on the same day\\s*40\\.00").containsPattern("TOTAL \\(BDT\\)\\s*160\\.00");
  }

  // ── Small steps ──────────────────────────────────────────────────────────────

  private static byte[] photo() throws IOException {
    var file = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB), "jpg", file);
    return file.toByteArray();
  }

  private UUID booked(Person customer, int day, int pickupWindow, int returnWindow, Map<String, Object> item) {
    return shop().tryToBook(customer, null, new Visits(shop().address(customer), Shop.day(day), pickupWindow, Shop.day(day), returnWindow), item).ok().id();
  }

  /** Booked for the same day, collected as booked, and in the shop. */
  private UUID inTheShop(Person customer, Map<String, Object> item) {
    var shop = shop();
    UUID order = booked(customer, 1 + DAYS.getAndIncrement() % 5, 1, 2, item);
    shop.delivery().api().post("/delivery/stops/" + shop.pickup(order) + "/count",
        shop.count(order, shop.seenByOffice(order).money("$.totalAmount"), (int) item.get("quantity"))).ok();
    shop.receive(order).ok();
    return order;
  }

  /** The day that was promised was yesterday, and everything that has happened was yesterday too. */
  private void aDayLater(UUID... orders) {
    for (UUID order : orders) {
      db.update("""
          update stops set day = ?::date, on_the_way_at = on_the_way_at - interval '1 day', arrived_at = arrived_at - interval '1 day',
            finished_at = finished_at - interval '1 day' where order_id = ? and trip_number = 1""", Shop.day(-1), order);
    }
  }

  private void nobodyWasHome(UUID order, boolean shopAtFault) {
    db.update("""
        update stops set state = 'nobody_home', arrived_at = now() - interval '1 day', second_call_at = now() - interval '1 day',
          finished_at = now() - interval '1 day', shop_at_fault = ? where order_id = ? and kind = 'delivery'""", shopAtFault, order);
  }

  private void pay(Person customer, UUID order, int amount) {
    customer.api().post("/orders/" + order + "/payments/bkash", "transactionId", "S7" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase()).ok();
    var accounts = shop().accounts().api();
    accounts.put("/payments/" + accounts.get("/orders/" + order + "/payments").ok().text("$[0].id") + "/verify", "amount", amount).ok();
  }

  private static Map<String, Object> visit(int day, int window) {
    return Api.fields("day", Shop.day(day), "windowId", window);
  }

  private static Answer move(Person who, UUID order, Map<String, Object> pickup, Map<String, Object> delivery, Boolean customersWish) {
    return who.api().patch("/orders/" + order + "/reschedule", "pickup", pickup, "delivery", delivery, "customersWish", customersWish);
  }

  private List<String> problems(UUID order) {
    return shop().operations().api().get("/admin/problems").ok().read("$[?(@.orderId == '" + order + "')].kind");
  }

  private static List<String> titles(Person person) {
    return person.api().get("/notifications").ok().read("$[*].title");
  }

  /** The newest message with this title. */
  private static String news(Person person, String title) {
    List<String> found = person.api().get("/notifications").ok().read("$[?(@.title == '" + title + "')].body");
    assertThat(found).as(title).isNotEmpty();
    return found.get(0);
  }
}
