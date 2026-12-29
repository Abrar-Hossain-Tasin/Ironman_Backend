package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.model.UserRole;
import com.ironman.support.Api;
import com.ironman.support.Api.Answer;
import com.ironman.support.Outbox;
import com.ironman.support.Person;
import com.ironman.support.Shop;
import com.ironman.support.Shop.Visits;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

/** What the shop decides about itself. It counts for everybody, so no other test runs meanwhile, and every number goes back at the end. */
@Isolated
class SettingsTest extends ApiTest {

  /** ST-11: the shift lead lowers a day, and customers can book only what still fits. */
  @Test
  void aDayTakesOnlyWhatFits() {
    var shop = shop();
    var ripon = shop.shiftLead().api();
    var sadia = customer();
    UUID home = shop.address(sadia);
    String day = Shop.day(27);
    ripon.put("/shop/limits/days/" + day, "open", true, "limit", 5, "reason", "Two ironers are away").ok();
    var visits = new Visits(home, Shop.day(20), 1, day, 2);
    shop.tryToBook(sadia, null, visits, shop.item(3, "Shirt", "Iron")).ok();
    assertThat(shop.tryToBook(sadia, null, visits, shop.item(3, "Shirt", "Iron")).refused(409).text("$.rule")).isEqualTo("day_is_full");
    shop.tryToBook(sadia, null, visits, shop.item(2, "Shirt", "Iron")).ok();
    assertThat(visitor().get("/services/slots?days=1&from=" + day).ok().<Integer>read("$[0].piecesLeft")).isZero();

    // Less than what is promised already: nobody loses a day
    var limits = ripon.put("/shop/limits/days/" + day, "open", true, "limit", 4, "reason", "Three are away").ok();
    var row = limits.<List<Map<String, Object>>>read("$.days[?(@.day=='" + day + "')]").get(0);
    assertThat(row).containsEntry("limit", 4).containsEntry("pieces", 5).containsEntry("visits", 2);
    assertThat(limits.text("$.changes[0].about")).isEqualTo(day);
    assertThat(limits.text("$.changes[0].oldValue") + limits.text("$.changes[0].newValue") + limits.text("$.changes[0].by")).isEqualTo("54" + shop.shiftLead().name());

    assertThat(shop.operations().api().get("/notifications").ok().text()).contains("1 too many on", "5 pieces are promised, and the shop can finish 4");

    // A holiday. The office hears that visits are planned
    ripon.put("/shop/limits/days/" + day, "open", false, "limit", 4, "note", "Eid", "reason", "Holiday").ok();
    var slot = visitor().get("/services/slots?days=1&from=" + day).ok();
    assertThat(slot.<Boolean>read("$[0].open")).isFalse();
    assertThat(slot.text("$[0].note")).isEqualTo("Eid");
    assertThat(shop.tryToBook(sadia, null, visits, shop.item(1, "Shirt", "Iron")).refused(409).text("$.rule")).isEqualTo("day_is_off");
    assertThat(shop.operations().api().get("/notifications").ok().text()).contains("is closed now", "2 visits are planned on this day");
    ripon.put("/shop/limits/days/" + Shop.day(-1), "open", false, "limit", 4, "reason", "Yesterday").refused(400);
    ripon.put("/shop/limits/days/" + day, "open", true, "limit", 250, "reason", "As before").ok();
  }

  @Test
  void theTimeOfAServiceAndTheUsualDay() {
    var shop = shop();
    var ripon = shop.shiftLead().api();
    var imran = customer();
    UUID home = shop.address(imran);
    UUID dryClean = shop.service("Dry Clean");
    var suit = shop.item(1, "Suit (coat and trousers)", "Dry Clean");
    var visits = new Visits(home, Shop.day(20), 1, Shop.day(23), 2);
    ripon.put("/shop/limits/services/" + dryClean, "days", 5, "reason", "The machine is away").ok();
    assertThat(shop.tryToBook(imran, null, visits, suit).refused(400).text("$.detail")).contains("needs 5 days");
    var limits = ripon.put("/shop/limits/services/" + dryClean, "days", 3, "reason", "It is back").ok();
    assertThat(limits.text("$.changes[0].about")).isEqualTo("Dry Clean");
    String promised = shop.tryToBook(imran, null, visits, suit).ok().text("$.orderNumber");
    ripon.put("/shop/limits/services/" + dryClean, "days", 4, "reason", "Broken again").ok();
    assertThat(shop.operations().api().get("/notifications").ok().text()).contains("Dry Clean needs 4 days now", promised);
    ripon.put("/shop/limits/services/" + dryClean, "days", 3, "reason", "As before").ok();

    // Closed on the weekday of the day after tomorrow in three weeks, and 100 pieces on a usual day
    LocalDate free = LocalDate.parse(Shop.day(28));
    int weekday = free.getDayOfWeek().getValue() % 7;
    var before = ripon.get("/shop/limits").ok();
    ripon.put("/shop/limits/usual", "limit", 100, "sameDayPieces", 101, "weeklyDayOff", weekday, "reason", "First month").refused(400); // more than the whole day
    var changed = ripon.put("/shop/limits/usual", "limit", 100, "weeklyDayOff", weekday, "reason", "First month").ok();
    try {
      assertThat(changed.<List<Boolean>>read("$.days[?(@.day=='" + free + "')].open")).containsExactly(false);
      assertThat(changed.<List<Integer>>read("$.days[?(@.day=='" + free.plusDays(2) + "')].limit")).containsExactly(100);
      assertThat(changed.<List<String>>read("$.changes[?(@.subject=='numbers')].what")).contains("piece_limit", "weekly_day_off");
      ripon.put("/shop/limits/usual", "limit", 100, "weeklyDayOff", weekday, "reason", "Again").refused(400);
    } finally {
      ripon.put("/shop/limits/usual", Api.fields("limit", before.read("$.usualLimit"), "weeklyDayOff", before.read("$.weeklyDayOff"), "reason", "As before")).ok();
    }
    assertThat(ripon.get("/shop/limits").ok().<List<Boolean>>read("$.days[?(@.day=='" + free + "')].open")).containsExactly(true);
  }

  /** The office chooses how the copy of a booking by phone goes out. Whoever books alone gets no SMS for it. */
  @Test
  void theOfficeChoosesTheCopyOfAnOrderByPhone() {
    var shop = shop();
    var rashed = shop.accounts().api();
    var before = rashed.get("/admin/numbers").ok();
    assertThat(before.text("$.phoneOrderCopy")).isEqualTo("sms");
    var caller = customer();
    db.update("update users set email_verified = true where id = ?", caller.id());
    try {
      bookedByPhone(shop, caller);
      waitUntil(() -> copies(caller.phone()).size() == 1);
      copyBy(rashed, before, "email");
      String mailed = bookedByPhone(shop, caller);
      assertThat(outbox.waitFor(caller.email(), mailed).body()).contains("BDT 80");
      copyBy(rashed, before, "none");
      String quiet = bookedByPhone(shop, caller);
      assertThat(ways(quiet, caller)).isEmpty();
      copyBy(rashed, before, "sms");
      UUID alone = shop.book(caller, shop.item(1, "Shirt", "Iron"));
      assertThat(ways(shop.seenByOffice(alone).text("$.orderNumber"), caller)).containsExactly("email");
      outbox.hasTheApp(caller.id());
      assertThat(ways(bookedByPhone(shop, caller), caller)).containsExactly("push"); // the message in the app costs nothing
      assertThat(copies(caller.phone())).hasSize(1);
    } finally {
      if (!"sms".equals(rashed.get("/admin/numbers").ok().text("$.phoneOrderCopy"))) {
        copyBy(rashed, before, "sms");
      }
    }
  }

  private List<String> copies(String phone) {
    return outbox.smsTo(phone).stream().map(Outbox.Sms::text).filter(text -> text.contains("order IRM") || text.contains("অর্ডার IRM")).toList();
  }

  private List<String> ways(String orderNumber, Person person) {
    return db.queryForList("select m.channel from message_outbox m join orders o on o.id = m.order_id where o.order_number = ? and m.user_id = ? and m.kind = 'booked'", String.class, orderNumber, person.id());
  }

  private String bookedByPhone(Shop shop, Person caller) {
    var office = shop.operations().api();
    UUID address = shop.address(caller);
    var items = List.of(shop.item(2, "Shirt", "Iron"));
    var quote = office.post("/admin/customers/" + caller.id() + "/quote", "items", items).ok();
    return office.post("/admin/customers/" + caller.id() + "/orders", "pickupAddressId", address, "deliveryAddressId", address, "pickupDay", Shop.day(2),
        "pickupWindowId", 1, "returnDay", Shop.day(6), "returnWindowId", 2, "paymentMethod", "cod", "items", items, "total", quote.money("$.total")).ok().text("$.orderNumber");
  }

  private static void copyBy(Api rashed, Answer numbers, String way) {
    Map<String, Object> all = new HashMap<>(numbers.<Map<String, Object>>read("$"));
    all.remove("changes");
    all.put("reason", "For a test");
    all.put("phoneOrderCopy", way);
    rashed.put("/admin/numbers", all).ok();
  }

  /** AD-15: an area has its usual delivery man, and an address outside gets a polite no. */
  @Test
  void anAreaHasItsDeliveryManAndCanBeSwitchedOff() {
    var shop = shop();
    var farzana = shop.operations().api();
    var arif = staff(UserRole.delivery_man);
    String name = "Lake side " + UUID.randomUUID().toString().substring(0, 6);
    var added = farzana.post("/admin/areas", area(name, arif, true)).ok();
    UUID id = UUID.fromString(added.<List<String>>read("$.areas[?(@.name=='" + name + "')].id").get(0));
    farzana.post("/admin/areas", area(name.toUpperCase(), arif, true)).refused(400);
    farzana.post("/admin/areas", area(name + " 2", customer(), true)).refused(404);
    assertThat(visitor().get("/services/areas").ok().<List<String>>read("$[*].name")).contains(name);

    var kamal = customer();
    UUID home = shop.addressIn(id, kamal);
    var visits = new Visits(home, Shop.day(20), 1, Shop.day(21), 2);
    var order = shop.tryToBook(kamal, null, visits, shop.item(1, "Shirt", "Iron")).ok();
    assertThat(order.text("$.pickup.deliveryMan")).isEqualTo(arif.name());
    var off = farzana.put("/admin/areas/" + id, area(name, null, false)).ok();
    assertThat(off.<List<String>>read("$.changes[?(@.about=='" + name + "')].what")).contains("served", "usual_delivery_man");
    assertThat(shop.tryToBook(kamal, null, visits, shop.item(1, "Shirt", "Iron")).refused(400).text("$.detail")).contains("do not come to this area yet");

    int visitsBefore = off.<Integer>read("$.windows[0].visits");
    farzana.put("/admin/windows/1", "visits", 1, "offered", true, "reason", "One man less").ok();
    assertThat(visitor().get("/services/slots?days=1&from=" + Shop.day(20)).ok().<Integer>read("$[0].windows[0].left")).isZero();
    farzana.put("/admin/windows/1", "visits", visitsBefore, "offered", true, "reason", "As before").ok();
  }

  /** AD-10: "Towel" gets a price and can be booked at once. Without a price, or with price 0, it cannot be booked. */
  @Test
  void aNewClothTypeCanBeBookedAsSoonAsItHasAPrice() {
    var shop = shop();
    var rashed = shop.accounts().api();
    var tanvir = customer();
    String name = "Towel " + UUID.randomUUID().toString().substring(0, 6);
    var towel = Api.fields("name", name, "nameBn", "তোয়ালে " + name.substring(6), "alwaysPhoto", false, "offered", true, "displayOrder", 90, "reason", "Guest houses ask for it");
    rashed.post("/admin/pricing/clothes", towel).ok();
    rashed.post("/admin/pricing/clothes", towel).refused(400);
    UUID id = shop.clothing(name);
    var visits = new Visits(shop.address(tanvir), Shop.day(20), 1, Shop.day(23), 2);
    assertThat(shop.tryToBook(tanvir, null, visits, shop.item(1, name, "Wash")).refused(400).text("$.detail")).contains("not offered");
    var price = Api.fields("clothingTypeId", id, "serviceCategoryId", shop.service("Wash"), "price", 0, "reason", "First price");
    rashed.post("/admin/pricing", price).refused(400);
    price.put("price", 15.5);
    rashed.post("/admin/pricing", price).refused(400); // nobody pays half a taka
    price.put("price", 15);
    rashed.post("/admin/pricing", price).ok();
    shop.tryToBook(tanvir, null, visits, shop.item(20, name, "Wash")).ok();
    // AD-14: the change is found by the English name and by the Bangla one
    for (String word : List.of(name, "তোয়ালে " + name.substring(6))) {
      var found = rashed.get("/admin/history?from=" + Shop.day(0) + "&to=" + Shop.day(0) + "&subject=price&q=" + word.replace(" ", "%20")).ok();
      assertThat(found.text("$.entries[0].newValue")).isEqualTo("15.00");
      assertThat(found.text("$.entries[0].by")).isEqualTo(shop.accounts().name());
    }
    towel.put("offered", false);
    rashed.put("/admin/pricing/clothes/" + id, towel).ok();
    assertThat(visitor().get("/services/pricing").ok().<List<String>>read("$[*].clothingTypeName")).doesNotContain(name);
  }

  /** A number that is added later must not be forgotten in the history. */
  @Test
  void theHistoryKnowsEveryNumberOfTheShop() {
    String view = db.queryForObject("select pg_get_viewdef('settings_changes'::regclass)", String.class);
    assertThat(db.queryForList("select column_name from information_schema.columns where table_schema = current_schema() and table_name = 'shop_settings'", String.class))
        .isNotEmpty().filteredOn(column -> !column.equals("following_since")).allSatisfy(column -> assertThat(view).contains("n." + column));
  }

  /** Rashed changes the charge, only Hasan the bKash number, and an order keeps the numbers it was booked with. */
  @Test
  void theNumbersOfTheShop() {
    var shop = shop();
    var rashed = shop.accounts().api();
    var hasan = shop.owner().api();
    var rafi = customer();
    var visits = new Visits(shop.address(rafi), Shop.day(20), 1, Shop.day(21), 2);
    var old = shop.tryToBook(rafi, null, visits, shop.item(1, "Shirt", "Iron")).ok();
    var before = rashed.get("/admin/numbers").ok();
    try {
      var changed = rashed.put("/admin/numbers", numbers(before, "deliveryCharge", 60)).ok();
      assertThat(changed.text("$.changes[0].what") + " " + changed.text("$.changes[0].oldValue") + " " + changed.text("$.changes[0].newValue")).isEqualTo("delivery_charge 40 60");
      assertThat(visitor().get("/services/numbers").ok().money("$.deliveryCharge")).isEqualByComparingTo("60");
      // The history of the shop says which number, and what it was before
      var line = rashed.get("/admin/history?from=" + Shop.day(0) + "&to=" + Shop.day(0) + "&subject=settings").ok();
      assertThat(line.text("$.entries[0].what") + " " + line.text("$.entries[0].oldValue") + " " + line.text("$.entries[0].newValue"))
          .isEqualTo("delivery_charge " + before.money("$.deliveryCharge").stripTrailingZeros().toPlainString() + " 60");
      assertThat(shop.tryToBook(rafi, null, visits, shop.item(1, "Shirt", "Iron")).ok().money("$.totalAmount")).isEqualByComparingTo("80");
      assertThat(rafi.api().get("/orders/" + old.text("$.id")).ok().money("$.totalAmount")).isEqualByComparingTo("60");

      rashed.put("/admin/numbers", numbers(changed, "bkashNumber", "01711111111")).refused(400);
      rashed.put("/admin/numbers", numbers(changed, "creditLimit", 5000)).refused(400);
      assertThat(visitor().get("/services/numbers").ok().<String>read("$.bkashNumber")).isEqualTo(before.<String>read("$.bkashNumber"));
      hasan.put("/admin/numbers", numbers(changed, "bkashNumber", "0171111")).refused(400);
      assertThat(hasan.put("/admin/numbers", numbers(changed, "bkashNumber", "01711111111")).ok().text("$.bkashNumber")).isEqualTo("+8801711111111");
      hasan.put("/admin/numbers", numbers(changed, "deliveryCharge", -1)).refused(400);
      assertThat(hasan.put("/admin/numbers", numbers(changed, "deliveryCharge", 40.5)).refused(400).text("$.detail")).contains("whole number"); // nobody pays half a taka
    } finally {
      hasan.put("/admin/numbers", numbers(before, "reason", "As before")).ok();
    }
  }

  /** The client's rule: pickup and return are free. Only the owner can change that, and an order keeps what it was booked with. */
  @Test
  void theOwnerSwitchesTheDeliveryChargeOnAndOff() {
    var shop = shop();
    var hasan = shop.owner().api();
    var rafi = customer();
    var visits = new Visits(shop.address(rafi), Shop.day(1), 1, Shop.day(2), 2);
    var shirt = shop.item(5, "Shirt", "Iron");
    UUID paying = shop.tryToBook(rafi, null, visits, shirt).ok().id();
    var before = hasan.get("/admin/numbers").ok();
    assertThat(before.<Boolean>read("$.deliveryChargeOn")).isTrue();
    assertThat(shop.accounts().api().put("/admin/numbers", numbers(before, "deliveryChargeOn", false)).refused(400).text("$.detail")).contains("Only the owner", "delivery is free");
    try {
      var off = hasan.put("/admin/numbers", numbers(before, "deliveryChargeOn", false)).ok();
      assertThat(off.text("$.changes[0].what") + " " + off.text("$.changes[0].oldValue") + " " + off.text("$.changes[0].newValue")).isEqualTo("delivery_charge_on on off");
      assertThat(off.money("$.deliveryCharge")).isEqualByComparingTo("40"); // kept for the day when it is switched on again
      assertThat(visitor().get("/services/numbers").ok().money("$.deliveryCharge")).isEqualByComparingTo("0");

      var free = shop.tryToBook(rafi, null, visits, shirt).ok();
      assertThat(free.money("$.deliveryCharge")).isEqualByComparingTo("0");
      assertThat(free.money("$.totalAmount")).isEqualByComparingTo("100");
      var stop = "/delivery/stops/" + free.text("$.pickup.id");
      var sohel = shop.delivery().api();
      assertThat(sohel.get(stop).ok().money("$.numbers.deliveryCharge")).isEqualByComparingTo("0");
      sohel.post(stop + "/count", shop.count(free.id(), 80, 4)).ok();
      // The order from before pays what its customer has seen, also after the count
      sohel.post("/delivery/stops/" + shop.pickup(paying) + "/count", shop.count(paying, 120, 4)).ok();
    } finally {
      hasan.put("/admin/numbers", numbers(before, "reason", "As before")).ok();
    }
    assertThat(shop.tryToBook(rafi, null, visits, shirt).ok().money("$.totalAmount")).isEqualByComparingTo("140");
  }

  /** The accounts admin sets the price of the same day and switches it off. What is booked stays as it was promised. */
  @Test
  void thePriceOfTheSameDayAndItsSwitch() {
    var shop = shop();
    var rashed = shop.accounts().api();
    var sadia = customer();
    UUID home = shop.address(sadia);
    var visits = new Visits(home, Shop.day(20), 1, Shop.day(20), 2);
    var shirts = shop.item(5, "Shirt", "Iron");
    var before = rashed.get("/admin/numbers").ok();
    try {
      var fixed = numbers(before, "sameDayType", "fixed");
      fixed.put("sameDayValue", 80);
      var changed = rashed.put("/admin/numbers", fixed).ok();
      assertThat(changed.<List<String>>read("$.changes[?(@.reason == 'For a test')].newValue")).contains("BDT 80");
      assertThat(visitor().get("/services/numbers").ok().text("$.sameDay.type")).isEqualTo("fixed");
      UUID order = shop.tryToBook(sadia, null, visits, shirts).ok().id();
      assertThat(shop.seenBy(sadia, order).money("$.totalAmount")).isEqualByComparingTo("220"); // 100 + 40 + 80
      rashed.put("/admin/numbers", numbers(changed, "sameDayValue", 80.5)).refused(400);
      var percent = numbers(changed, "sameDayType", "percent");
      percent.put("sameDayValue", 301);
      assertThat(rashed.put("/admin/numbers", percent).refused(400).text("$.detail")).contains("at most 300 percent");

      rashed.put("/admin/numbers", numbers(changed, "sameDayOn", false)).ok();
      assertThat(visitor().get("/services/numbers").ok().text("$.sameDay")).isNull();
      assertThat(sameDayLeft(Shop.day(20))).isZero();
      var quote = sadia.api().post("/orders/quote", "items", List.of(shirts), "sameDay", true).ok();
      assertThat(quote.text("$.sameDay")).isNull();
      assertThat(quote.money("$.total")).isEqualByComparingTo("140");
      assertThat(shop.tryToBook(sadia, null, visits, shirts).refused(400).text("$.detail")).isEqualTo("The work needs 1 day. Please choose a return day from " + Shop.day(21) + " on.");
      // What is promised can still move on its day, but not to another one
      var move = "/orders/" + order + "/reschedule";
      sadia.api().patch(move, "delivery", Api.fields("day", Shop.day(20), "windowId", 3)).ok();
      sadia.api().patch(move, "pickup", Api.fields("day", Shop.day(21), "windowId", 1), "delivery", Api.fields("day", Shop.day(21), "windowId", 3)).refused(400);
      assertThat(shop.seenBy(sadia, order).money("$.totalAmount")).isEqualByComparingTo("220");
    } finally {
      rashed.put("/admin/numbers", numbers(before, "reason", "As before")).ok();
    }
  }

  /** Ripon says what the shop can do in a day. Then nobody is promised more. */
  @Test
  void theShiftLeadSaysWhatIsPossibleOnTheSameDay() {
    var shop = shop();
    var ripon = shop.shiftLead().api();
    var sadia = customer();
    UUID home = shop.address(sadia);
    var visits = new Visits(home, Shop.day(23), 1, Shop.day(23), 2);
    var before = ripon.get("/shop/limits").ok();
    UUID iron = shop.service("Iron");
    var usual = Api.fields("limit", before.read("$.usualLimit"), "weeklyDayOff", before.read("$.weeklyDayOff"), "sameDayPieces", 5, "reason", "Only five for now");
    shop.accounts().api().put("/shop/limits/usual", usual).refused(403);
    var limits = ripon.put("/shop/limits/usual", usual).ok();
    try {
      assertThat(limits.<Integer>read("$.sameDayPieces")).isEqualTo(5);
      assertThat(limits.<List<String>>read("$.changes[?(@.reason == 'Only five for now')].what")).containsExactly("same_day_pieces");
      UUID three = shop.tryToBook(sadia, null, visits, shop.item(3, "Shirt", "Iron")).ok().id();
      assertThat(sameDayLeft(Shop.day(23))).isEqualTo(2);
      assertThat(ripon.get("/shop/limits").ok().<List<Integer>>read("$.days[?(@.day == '" + Shop.day(23) + "')].sameDay")).containsExactly(3);
      var full = shop.tryToBook(sadia, null, visits, shop.item(3, "Shirt", "Iron")).refused(409);
      assertThat(full.text("$.rule")).isEqualTo("same_day_is_full");
      assertThat(full.text("$.detail")).isEqualTo("Too many pieces are promised for the same day already. Please choose a later return day.");
      // A normal order comes back on this day all the same
      shop.tryToBook(sadia, null, new Visits(home, Shop.day(22), 1, Shop.day(23), 2), shop.item(3, "Shirt", "Iron")).ok();
      UUID next = shop.tryToBook(sadia, null, new Visits(home, Shop.day(24), 1, Shop.day(24), 2), shop.item(3, "Shirt", "Iron")).ok().id();
      // Nobody moves into a day that is full
      sadia.api().patch("/orders/" + three + "/reschedule", "pickup", Api.fields("day", Shop.day(24), "windowId", 1), "delivery", Api.fields("day", Shop.day(24), "windowId", 3)).refused(409);
      sadia.api().put("/orders/" + next + "/cancel").ok();
      sadia.api().patch("/orders/" + three + "/reschedule", "pickup", Api.fields("day", Shop.day(24), "windowId", 1), "delivery", Api.fields("day", Shop.day(24), "windowId", 3)).ok();
      assertThat(sameDayLeft(Shop.day(23))).isEqualTo(5);

      ripon.put("/shop/limits/services/" + iron, "days", 1, "sameDayHours", 5, "reason", "One iron is broken").ok();
      assertThat(shop.tryToBook(sadia, null, visits, shop.item(1, "Shirt", "Iron")).refused(400).text("$.detail")).contains("needs 5 hours");
      var never = ripon.put("/shop/limits/services/" + iron, "days", 1, "sameDayHours", 0, "reason", "Both are broken").ok();
      assertThat(never.<List<Integer>>read("$.services[?(@.id == '" + iron + "')].sameDayHours")).containsOnlyNulls();
      assertThat(never.text("$.changes[0].what") + " " + never.text("$.changes[0].oldValue") + " " + never.text("$.changes[0].newValue")).isEqualTo("same_day_hours 5 null");
      assertThat(shop.tryToBook(sadia, null, visits, shop.item(1, "Shirt", "Iron")).refused(400).text("$.detail")).startsWith("Iron never comes back on the same day.");
      ripon.put("/shop/limits/services/" + iron, "days", 1, "sameDayHours", 9, "reason", "Too long").refused(400);
      // A page that does not know about the same day changes nothing of it
      ripon.put("/shop/limits/services/" + iron, "days", 2, "reason", "Slower").ok();
      assertThat(ripon.get("/shop/limits").ok().<List<Integer>>read("$.services[?(@.id == '" + iron + "')].sameDayHours")).containsOnlyNulls();
    } finally {
      ripon.put("/shop/limits/services/" + iron, "days", 1, "sameDayHours", 2, "reason", "As before").ok();
      ripon.put("/shop/limits/usual", Api.fields("limit", before.read("$.usualLimit"), "weeklyDayOff", before.read("$.weeklyDayOff"), "sameDayPieces", before.read("$.sameDayPieces"),
          "reason", "As before")).ok();
    }
  }

  private int sameDayLeft(String day) {
    return visitor().get("/services/slots?days=1&from=" + day).ok().<Integer>read("$[0].sameDayLeft");
  }

  private static Map<String, Object> numbers(Answer now, String what, Object value) {
    Map<String, Object> all = new HashMap<>(now.<Map<String, Object>>read("$"));
    all.remove("changes");
    all.put("reason", "For a test");
    all.put(what, value);
    return all;
  }

  private static Map<String, Object> area(String name, Person man, boolean served) {
    return Api.fields("name", name, "nameBn", "এলাকা " + name, "usualDeliveryManId", man == null ? null : man.id(), "served", served, "displayOrder", 9, "reason", "More customers");
  }
}
