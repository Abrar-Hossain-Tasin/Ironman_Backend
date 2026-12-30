package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.support.Api;
import com.ironman.support.Api.Answer;
import com.ironman.support.Shop;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The customer calls: "One shirt more", or after the pickup "I gave you four, not three." */
class CountChangeTest extends ApiTest {

  /** Nothing is changed before the customer has heard the new total. */
  @Test
  void theOfficeCorrectsTheCountWhileTheBagIsClosed() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.inTheShop(customer, shop.item(3, "Shirt", "Iron"), shop.item(1, "Pant", "Iron"));
    var office = shop.operations().api();
    String path = "/admin/orders/" + order + "/count";
    var now = office.get(path).ok();
    assertThat(now.<List<Integer>>read("$.lines[*].now")).containsExactly(3, 1);
    assertThat(now.<List<Integer>>read("$.lines[*].least")).containsExactly(0, 0);
    assertThat(now.<Boolean>read("$.canAdd")).isTrue();

    var wanted = wanted(now, List.of(shop.item(1, "Jacket", "Iron")), 4, 0);
    var before = shop.seenByOffice(order);
    var total = office.post(path + "/total", wanted).ok();
    assertThat(total.<Integer>read("$.pieces")).isEqualTo(5);
    assertThat(shop.seenByOffice(order).money("$.totalAmount")).isEqualByComparingTo(before.money("$.totalAmount"));

    wanted.put("total", total.money("$.total").add(java.math.BigDecimal.ONE));
    wanted.put("agreedName", "Neighbour Mina");
    office.post(path, wanted).refused(400); // she heard another amount
    wanted.put("total", total.money("$.total"));
    wanted.put("agreedName", " ");
    office.post(path, wanted).refused(400);
    wanted.put("agreedName", "Neighbour Mina");
    shop.accounts().api().post(path, wanted).refused(403);
    var changed = office.post(path, wanted).ok();
    assertThat(changed.money("$.totalAmount")).isEqualByComparingTo(total.money("$.total"));
    assertThat(changed.<List<Integer>>read("$.items[*].pieces")).containsExactly(4, 0, 1);
    assertThat(customer.api().get("/notifications").ok().text()).contains("5 pieces", "Agreed by Neighbour Mina in a call");

    // The shop counts what was agreed on last, so nothing is missing and nothing is too much
    shop.open(order, 4, 0, 1).ok();
    assertThat(shop.seenOnBoard(order).<List<String>>read("$.parts[*].lines[*].pieces[*].mark")).containsOnlyNulls();
    assertThat(problems(shop, order)).isEmpty();
    shop.pack(order);
  }

  @Test
  void afterTheBagIsOpenOnlyUntilTheWorkBegins() {
    var shop = shop();
    UUID order = shop.inTheShop(customer(), shop.item(3, "Shirt", "Wash"), shop.item(2, "Shirt", "Iron"));
    var office = shop.operations().api();
    String path = "/admin/orders/" + order + "/count";
    shop.open(order, 2, 2).ok(); // one is missing
    var now = office.get(path).ok();
    assertThat(now.<Boolean>read("$.canAdd")).isTrue();
    office.post(path + "/total", wanted(now, List.of(), 3, 2)).refused(400); // as it is
    office.post(path + "/total", wanted(now, List.of(), 0, 0)).refused(400);
    var fewer = wanted(now, List.of(), 2, 3);
    fewer.put("total", office.post(path + "/total", fewer).ok().money("$.total"));
    fewer.put("agreedName", "Neighbour Mina");
    office.post(path, fewer).ok();
    var pieces = shop.seenOnBoard(order);
    assertThat(pieces.<List<String>>read("$.parts[*].lines[*].pieces[*].mark")).doesNotContain("missing"); // the missing one went first
    assertThat(pieces.<List<Integer>>read("$.parts[*].lines[*].pieces[*].tag")).hasSize(5).doesNotContainNull();

    shop.next(shop.part(order, "laundry"), "sorted").ok();
    assertThat(office.get(path).ok().text("$.whyNot")).contains("work has begun");
    office.post(path + "/total", wanted(now, List.of(), 1, 3)).refused(400);
  }

  /** What was taken off the count is not "not begun", and one correction is one line of the history. */
  @Test
  void aStoppedOrderCountsOnlyWhatIsThere() {
    var shop = shop();
    UUID order = shop.inTheShop(customer(), shop.item(5, "Shirt", "Iron"));
    var office = shop.operations().api();
    String path = "/admin/orders/" + order + "/count";
    var fewer = wanted(office.get(path).ok(), List.of(), 2);
    fewer.put("total", office.post(path + "/total", fewer).ok().money("$.total"));
    fewer.put("agreedName", "Neighbour Mina");
    office.post(path, fewer).ok();
    var history = office.get("/admin/orders/" + order + "/history").ok();
    assertThat(history.<List<String>>read("$[?(@.what == 'number_of_clothes')].newValue")).containsExactly("2 × Shirt, Iron");
    var stopped = office.post("/admin/orders/" + order + "/stop", "text", "The customer cancels").ok();
    assertThat(stopped.<Integer>read("$.stopped.untouched")).isEqualTo(2);
  }

  /** The office typed "Iron" on the phone, and it is a jacket that has to be cleaned. Its tag hangs on it already. */
  @Test
  void inAnOpenBagAGarmentGetsAnotherServiceAndKeepsItsTag() {
    var shop = shop();
    UUID order = shop.inTheShop(customer(), shop.item(2, "Shirt", "Iron"));
    var office = shop.operations().api();
    String path = "/admin/orders/" + order + "/count";
    List<Integer> tags = shop.open(order, 2).ok().read("$.parts[*].lines[*].pieces[*].tag");
    var other = wanted(office.get(path).ok(), List.of(shop.item(2, "Suit (coat and trousers)", "Dry Clean")), 0);
    agree(office, path, other).ok();
    var seen = shop.seenOnBoard(order);
    assertThat(seen.<List<Integer>>read("$.parts[*].lines[*].pieces[*].tag")).containsExactlyInAnyOrderElementsOf(tags);
    assertThat(shop.seenByOffice(order).<List<String>>read("$.parts[?(@.kind=='dry_cleaning')].step")).containsExactly("sorted");
    assertThat(shop.seenByOffice(order).text("$.status")).isEqualTo("sorted");
    shop.next(shop.part(order, "dry_cleaning"), "sorted").ok();
    assertThat(office.get(path).ok().text("$.whyNot")).contains("work has begun");
    shop.pack(order);
    assertThat(shop.seenByOffice(order).text("$.status")).isEqualTo("delivery_planned");
  }

  @Test
  void beforeThePickupTheOfficeChangesTheClothes() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.book(customer, shop.item(1, "Shirt", "Iron"), shop.item(2, "Pant", "Iron"));
    var office = shop.operations().api();
    String path = "/admin/orders/" + order + "/count";
    var now = office.get(path).ok();
    assertThat(now.text("$.whyNot")).isNull();
    assertThat(now.<List<Integer>>read("$.lines[*].now")).containsExactly(1, 2);
    office.post(path + "/total", wanted(now, List.of(), 1, 2)).refused(400); // as it is
    assertThat(office.post(path + "/total", wanted(now, List.of(), 0, 0)).refused(400).text("$.detail")).contains("cancel the order");
    var other = wanted(now, List.of(shop.item(1, "Jacket", "Wash+Iron")), 3, 0);
    var changed = agree(office, path, other).ok();
    assertThat(changed.<List<Integer>>read("$.items[*].quantity")).containsExactly(3, 1); // the empty line is not shown
    assertThat(changed.<Object>read("$.items[0].counted")).isNull(); // nobody has counted yet
    assertThat(customer.api().get("/notifications").ok().text()).contains("Other clothes in your order", "4 pieces", "Agreed by Neighbour Mina in a call");
    assertThat(office.get("/admin/orders/" + order + "/history").ok().<List<String>>read("$[?(@.what == 'number_of_clothes')].newValue"))
        .containsExactlyInAnyOrder("3 × Shirt, Iron", "0 × Pant, Iron", "1 × Jacket, Wash+Iron");
    assertThat(office.get(path).ok().<List<Integer>>read("$.lines[*].now")).containsExactly(3, 1);

    // The delivery man counts what is in the order now
    var total = shop.seenByOffice(order).money("$.totalAmount");
    shop.delivery().api().post("/delivery/stops/" + shop.pickup(order) + "/count", shop.count(order, total, 3, 1)).ok();
    assertThat(shop.seenByOffice(order).money("$.totalAmount")).isEqualByComparingTo(total);
    shop.receive(order).ok();
    shop.open(order, 3, 0, 1).ok(); // the empty line is still a line of the bag
    shop.pack(order);
    assertThat(refusedBy("update order_items set quantity = 9 where order_id = ?", order)).contains("stays as it was after the pickup");
  }

  /** He loaded his list before the office changed the order, and has no internet at the door. */
  @Test
  void aCountFromAnOldListIsLoadedAgain() {
    var shop = shop();
    UUID order = shop.book(customer(), shop.item(1, "Shirt", "Iron"));
    var old = shop.count(order, shop.seenByOffice(order).money("$.totalAmount"), 1);
    var office = shop.operations().api();
    String path = "/admin/orders/" + order + "/count";
    agree(office, path, wanted(office.get(path).ok(), List.of(shop.item(1, "Pant", "Iron")), 1)).ok();
    String count = "/delivery/stops/" + shop.pickup(order) + "/count";
    assertThat(shop.delivery().api().post(count, old).refused(400).text("$.detail")).contains("load the page again");
    var now = java.time.Instant.now();
    old.put("tap", Api.fields("id", UUID.randomUUID(), "doneAt", now.minusSeconds(3600), "sentAt", now, "late", true));
    shop.delivery().api().post(count, old).ok(); // the clothes are with him already
    assertThat(shop.seenByOffice(order).<List<Integer>>read("$.items[*].pieces")).containsExactly(1, 0);
  }

  @Test
  void onTheWayOnlyTheDeliveryManCounts() {
    var shop = shop();
    UUID order = shop.book(customer(), shop.item(1, "Shirt", "Iron"));
    shop.delivery().api().post("/delivery/stops/" + shop.pickup(order) + "/on-my-way", "tap", Shop.tap(0)).ok();
    var office = shop.operations().api();
    assertThat(office.get("/admin/orders/" + order + "/count").ok().text("$.whyNot")).contains("on the way to the customer");
    UUID cancelled = shop.book(customer(), shop.item(1, "Shirt", "Iron"));
    office.put("/orders/" + cancelled + "/cancel", "reason", "Called us").ok();
    assertThat(office.get("/admin/orders/" + cancelled + "/count").ok().text("$.whyNot")).contains("cancelled");
    assertThat(refusedBy("update order_items set quantity = 9 where order_id = ?", cancelled)).isNotEmpty();
  }

  /** More pieces need room on the return day, fewer do not. */
  @Test
  void moreClothesNeedRoomOnTheReturnDay() {
    var shop = shop();
    var customer = customer();
    String day = Shop.day(29);
    var visits = new Shop.Visits(shop.address(customer), Shop.day(25), 1, day, 2);
    UUID order = shop.tryToBook(customer, null, visits, shop.item(3, "Shirt", "Iron")).ok().id();
    db.update("update shop_days set piece_limit = 4 where day = ?::date", day);
    var office = shop.operations().api();
    String path = "/admin/orders/" + order + "/count";
    var now = office.get(path).ok();
    assertThat(agree(office, path, wanted(now, List.of(), 5)).refused(400).text("$.detail")).contains("Too many pieces");
    agree(office, path, wanted(now, List.of(), 4)).ok();
    db.update("update shop_days set piece_limit = 1 where day = ?::date", day);
    agree(office, path, wanted(now, List.of(), 2)).ok();
  }

  private String refusedBy(String sql, Object... values) {
    try {
      db.update(sql, values);
      return "";
    } catch (org.springframework.dao.DataAccessException ex) {
      return ex.getMessage();
    }
  }

  /** Asks for the total, and the customer says yes to it. */
  private static Answer agree(Api office, String path, Map<String, Object> wanted) {
    wanted.put("total", office.post(path + "/total", wanted).ok().money("$.total"));
    wanted.put("agreedName", "Neighbour Mina");
    return office.post(path, wanted);
  }

  /** Who left the shop with a bag stands under the problems, or nobody looks for it. */
  @Test
  void clothesWithSomebodyWhoLeftAreAProblem() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.book(customer, shop.item(2, "Shirt", "Iron"));
    var gone = staff(com.ironman.model.UserRole.delivery_man);
    shop.give(shop.pickup(order), gone).ok();
    gone.api().post("/delivery/stops/" + shop.pickup(order) + "/count", shop.count(order, shop.seenByOffice(order).money("$.totalAmount"), 2)).ok();
    assertThat(problems(shop, order)).isEmpty();
    assertThat(shop.seenByOffice(order).text("$.withWhoLeft")).isNull();
    assertThat(shop.seenByOffice(order).text("$.pickup.deliveryManPhone")).isEqualTo(gone.phone());
    db.update("update users set is_active = false where id = ?", gone.id());
    assertThat(shop.seenByOffice(order).text("$.withWhoLeft")).isEqualTo(gone.name());
    assertThat(shop.seenBy(customer, order).text("$.withWhoLeft")).isNull();
    assertThat(shop.seenBy(customer, order).text("$.pickup.deliveryManPhone")).isNull();
    assertThat(problems(shop, order)).containsExactly("with_who_left");
    assertThat(shop.operations().api().get("/admin/problems").ok().<List<String>>read("$[?(@.orderId=='" + order + "')].person")).containsExactly(gone.name());
    shop.receive(order).ok();
    assertThat(problems(shop, order)).isEmpty();
    assertThat(shop.seenByOffice(order).text("$.withWhoLeft")).isNull();
  }

  @Test
  void theOfficeSeesDaysWithVisitsThatNobodyHas() {
    var shop = shop();
    var customer = customer();
    UUID nobodys = area(null, true);
    shop.tryToBook(customer, null, new Shop.Visits(shop.addressIn(nobodys, customer), Shop.day(22), 1, Shop.day(25), 2), shop.item(1, "Shirt", "Iron")).ok();
    var days = shop.operations().api().get("/admin/stops/nobody").ok();
    assertThat(days.<List<String>>read("$[*].day")).contains(Shop.day(22), Shop.day(25)).doesNotContain(Shop.day(0)).isSorted();
  }

  private List<String> problems(Shop shop, UUID order) {
    return shop.operations().api().get("/admin/problems").ok().read("$[?(@.orderId == '" + order + "')].kind");
  }

  private static Map<String, Object> wanted(Answer now, List<Map<String, Object>> more, int... quantities) {
    List<String> ids = now.read("$.lines[*].itemId");
    var lines = new ArrayList<Map<String, Object>>();
    for (int i = 0; i < quantities.length; i++) {
      lines.add(Api.fields("itemId", ids.get(i), "quantity", quantities[i]));
    }
    return new HashMap<>(Api.fields("lines", lines, "more", more));
  }
}
