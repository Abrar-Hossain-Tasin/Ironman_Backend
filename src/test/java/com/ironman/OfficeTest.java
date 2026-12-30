package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ironman.model.UserRole;
import com.ironman.support.Api;
import com.ironman.support.Api.Answer;
import com.ironman.support.Shop;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OfficeTest extends ApiTest {

  @Test
  void aNewPriceNeedsAReasonAndCountsFromNowOn() {
    var shop = shop();
    var admin = shop.accounts().api();
    var customer = customer();
    UUID jacket = shop.clothing("Jacket");
    UUID steam = shop.service("Steam");
    UUID before = shop.book(customer, shop.item(2, "Jacket", "Steam"));
    var total = shop.seenBy(customer, before).money("$.totalAmount");

    for (Object wrong : new Object[] {0, -5, null, "9.999"}) {
      setPrice(admin, steam, jacket, wrong, "Reason").refused(400);
    }
    setPrice(admin, steam, jacket, 95, null).refused(400);
    setPrice(admin, steam, jacket, 95, " ").refused(400);
    String price = setPrice(admin, steam, jacket, 95, "The new steam machine").ok().text("$.id");
    setPrice(admin, steam, jacket, 95, "Again").refused(400); // it is the price already

    assertThat(visitor().get("/services/pricing/" + steam + "/" + jacket).ok().money("$.price")).isEqualByComparingTo("95");
    assertThat(shop.seenBy(customer, before).money("$.totalAmount")).isEqualByComparingTo(total);
    var history = admin.get("/admin/pricing/history").ok();
    String now = "$[?(@.id=='" + price + "')]";
    assertThat(history.<List<String>>read(now + ".reason")).containsExactly("The new steam machine");
    assertThat(history.<List<String>>read(now + ".setBy")).containsExactly(shop.accounts().name());
    assertThat(history.<List<Object>>read(now + ".effectiveTo")).containsOnlyNulls();
    assertThat(history.<List<Object>>read("$[?(@.clothingTypeName=='Jacket' && @.serviceCategoryName=='Steam')]")).hasSize(2);

    admin.put("/admin/pricing/" + price + "/end").refused(400);
    admin.put("/admin/pricing/" + price + "/end", "reason", "The machine is broken").ok();
    admin.put("/admin/pricing/" + price + "/end", "reason", "Again").refused(400);
    visitor().get("/services/pricing/" + steam + "/" + jacket).refused(404);
    shop.tryToBook(customer, null, shop.item(1, "Jacket", "Steam")).refused(400);
    assertThat(db.queryForObject("select reason from change_log where subject_id = ? and what = 'price_steam'", String.class,
        jacket.toString())).isEqualTo("The machine is broken");
    setPrice(admin, steam, jacket, 90, "Repaired").ok();
    assertThat(visitor().get("/services/pricing/" + steam + "/" + jacket).ok().money("$.price")).isEqualByComparingTo("90");
  }

  private static Answer setPrice(Api admin, UUID service, UUID clothing, Object price, String reason) {
    return admin.post("/admin/pricing", "serviceCategoryId", service, "clothingTypeId", clothing, "price", price, "reason", reason);
  }

  @Test
  void theShopComesOnlyToItsAreas() {
    UUID notYet = area(null, false);
    var customer = customer();
    var areas = visitor().get("/services/areas").ok();
    assertThat(areas.<List<String>>read("$[*].id")).contains(shop().area().toString()).doesNotContain(notYet.toString());
    assertThat(areas.text()).doesNotContain(shop().delivery().id().toString()); // who comes is not for everybody
    for (Object wrong : new Object[] {notYet, UUID.randomUUID(), null, "Dhaka"}) {
      customer.api().post("/users/me/addresses", "label", "Home", "addressLine1", "House 7", "areaId", wrong, "city", "Dhaka",
          "defaultAddress", true).refused(400);
    }
    // What is wrong, and in which field
    assertThat(customer.api().post("/users/me/addresses", "label", "x".repeat(41), "addressLine1", "House 7", "areaId", shop().area(), "city", "Dhaka", "defaultAddress", true).refused(400).text("$.detail"))
        .isEqualTo("This text is too long. At most 40 letters fit. (Address name)");
    assertThat(customer.api().post("/users/me/addresses", "label", "Home", "addressLine1", "House 7", "areaId", shop().area(), "city", "Dhaka", "postalCode", "abcxyz", "defaultAddress", true).refused(400).text("$.detail"))
        .contains("A postal code has 4 digits.");
    var address = customer.api().post("/users/me/addresses", "label", "Home", "addressLine1", "House 7", "areaId", shop().area(),
        "city", "Dhaka", "defaultAddress", true).ok();
    assertThat(address.text("$.area")).startsWith("Area ");
    assertThat(address.text("$.contactWay")).isEqualTo("message");
  }

  @Test
  void aCouponLowersThePriceAndEndsAfterItsUses() {
    var shop = shop();
    var admin = shop.owner().api();
    UUID coupon = admin.post("/admin/coupons", "code", "TENOFF", "description", "Ten percent", "discountType", "percent",
        "discountValue", 10, "minOrderAmount", 50, "maxUses", 5, "maxUsesPerUser", 1, "active", true).ok().id();
    var customer = customer();
    assertThat(customer.api().get("/coupons/active").ok().text()).contains("TENOFF");
    shop.tryToBook(customer, "TENOFF", shop.item(1, "Shirt", "Iron")).refused(400); // too small
    var order = shop.tryToBook(customer, "tenoff", shop.item(5, "Shirt", "Iron")).ok();
    assertThat(order.money("$.totalAmount")).isEqualByComparingTo("130"); // 100 of work, 10 off, 40 for the delivery
    shop.tryToBook(customer, "TENOFF", shop.item(5, "Shirt", "Iron")).refused(400); // once for each person
    admin.put("/admin/coupons/" + coupon, "code", "TENOFF", "discountType", "fixed", "discountValue", 30, "minOrderAmount", 0,
        "maxUsesPerUser", 1, "active", true, "reason", "The first week is over").ok();
    assertThat(shop.tryToBook(customer(), "TENOFF", shop.item(5, "Shirt", "Iron")).ok().money("$.totalAmount")).isEqualByComparingTo("110");
    admin.put("/admin/coupons/" + coupon, "code", "TENOFF", "discountType", "fixed", "discountValue", 30.5, "reason", "Half a taka").refused(400);
    admin.put("/admin/coupons/" + coupon, "code", "TENOFF", "discountType", "percent", "discountValue", 10, "maxDiscountAmount", 25.5, "reason", "Half a taka").refused(400);
    for (String end : List.of("2027-02-28T18:00:00Z", "2027-03-01T18:00:00Z")) {
      assertThat(admin.put("/admin/coupons/" + coupon, "code", "TENOFF", "discountType", "percent", "discountValue", 10, "validFrom", "2027-03-01T18:00:00Z",
          "validTo", end, "reason", "It ends before it begins").refused(400).text("$.detail")).contains("end after it begins");
    }
    admin.delete("/admin/coupons/" + coupon).ok();
    shop.tryToBook(customer(), "TENOFF", shop.item(5, "Shirt", "Iron")).refused(400);
    assertThat(admin.get("/admin/coupons").ok().text()).contains("TENOFF");
  }

  /** Who has made a coupon for free laundry, and who has changed it. */
  @Test
  void everyChangeOfACouponStaysInTheHistory() {
    var owner = shop().owner().api();
    var coupon = Api.fields("code", "ALLFREE", "description", "For the cousin", "discountType", "percent", "discountValue", 100, "active", true);
    UUID id = owner.post("/admin/coupons", coupon).ok().id();
    coupon.putAll(Map.of("description", "For everybody", "discountValue", 50.00, "maxUses", 20, "validTo", "2027-03-01T12:00:00Z"));
    owner.put("/admin/coupons/" + id, coupon).refused(400); // why?
    coupon.put("reason", "Too much");
    owner.put("/admin/coupons/" + id, coupon).ok();
    coupon.put("discountValue", 50);
    owner.put("/admin/coupons/" + id, coupon).ok(); // 50 and 50.00 are the same
    owner.delete("/admin/coupons/" + id).ok();
    owner.delete("/admin/coupons/" + id).ok();

    var found = shop().accounts().api().get("/admin/history?from=" + Shop.day(0) + "&to=" + Shop.day(0) + "&subject=coupon&q=allfree").ok();
    assertThat(found.<List<String>>read("$.entries[*].what")).containsExactlyInAnyOrder("coupon_created", "discount", "max_uses", "valid_to", "description", "active");
    assertThat(found.<List<String>>read("$.entries[*].by")).containsOnly(shop().owner().name());
    assertThat(found.<List<String>>read("$.entries[?(@.what=='coupon_created')].newValue")).containsExactly("100% off, any number of uses");
    assertThat(found.<List<String>>read("$.entries[?(@.what=='discount')].oldValue")).containsExactly("100% off");
    assertThat(found.<List<String>>read("$.entries[?(@.what=='max_uses')].oldValue")).containsExactly("no limit");
    assertThat(found.<List<String>>read("$.entries[?(@.what=='valid_to')].newValue")).containsExactly("1 Mar 2027, 6:00 pm");
    assertThat(found.<List<String>>read("$.entries[?(@.what=='discount')].reason")).containsExactly("Too much");
    assertThat(found.text()).doesNotContain("cousin"); // a name does not belong into the history
  }

  @Test
  void theOperationsAdminMakesAndChangesStaffAccounts() {
    var admin = shop().operations().api();
    String phone = newPhone();
    Object[] account = {"fullName", "New Person", "phone", phone, "password", PASSWORD, "roles", List.of("ironer")};
    customer().api().post("/auth/admin/create-staff", account).refused(403);
    shop().accounts().api().post("/auth/admin/create-staff", account).refused(403);
    visitor().post("/auth/admin/create-staff", account).refused(401);
    UUID id = admin.post("/auth/admin/create-staff", account).ok().id();
    admin.post("/auth/admin/create-staff", account).refused(400);
    var person = signedIn(phone, PASSWORD);
    assertThat(person.get("/users/me").ok().text("$.passwordFromOffice")).isEqualTo("true");
    person.put("/users/me/password", "currentPassword", PASSWORD, "newPassword", "My-own-pass-1").ok();
    assertThat(person.get("/users/me").ok().text("$.passwordFromOffice")).isEqualTo("false");

    admin.put("/auth/admin/staff/" + id, "fullName", "New Person", "phone", phone, "roles", List.of("packer"), "active", true).refused(400);
    admin.put("/auth/admin/staff/" + id, "fullName", "New Person", "phone", phone, "roles", List.of("packer"), "active", true,
        "reason", "Better at packing").ok();
    assertThat(admin.get("/admin/staff?role=packer").ok().text()).contains(id.toString());
    assertThat(person.get("/users/me").ok().text("$.role")).isEqualTo("packer");

    admin.put("/auth/admin/staff/" + id + "/reset-password", "newPassword", "Other-pass-1", "reason", "Forgot it").ok();
    person.get("/users/me").refused(401);
    visitor().post("/auth/login", "login", phone, "password", PASSWORD).refused(401);
    assertThat(signedIn(phone, "Other-pass-1").get("/users/me").ok().text("$.passwordFromOffice")).isEqualTo("true");
    admin.put("/auth/admin/staff/" + UUID.randomUUID(), "fullName", "Nobody", "phone", newPhone(), "roles", List.of("packer"), "active", true,
        "reason", "Test").refused(404);
    admin.put("/auth/admin/staff/" + customer().id() + "/deactivate", "reason", "Test").refused(404);
  }

  @Test
  void onlyTheOwnerDecidesAboutAdmins() {
    var operations = shop().operations();
    var owner = shop().owner();
    Object[] admin = {"fullName", "Second Admin", "phone", newPhone(), "password", PASSWORD, "roles", List.of("accounts_admin"),
        "ownPassword", PASSWORD};
    operations.api().post("/auth/admin/create-staff", admin).refused(403);
    UUID id = owner.api().post("/auth/admin/create-staff", admin).ok().id();
    var ironer = staff(UserRole.ironer);
    operations.api().put("/auth/admin/staff/" + ironer.id(), "fullName", ironer.name(), "phone", ironer.phone(),
        "roles", List.of("operations_admin"), "active", true, "reason", "Test").refused(403);
    for (UUID above : List.of(id, owner.id(), operations.id())) {
      operations.api().put("/auth/admin/staff/" + above + "/deactivate", "reason", "Test").refused(403);
      operations.api().put("/auth/admin/staff/" + above + "/reset-password", "newPassword", PASSWORD, "reason", "Test").refused(403);
    }
    assertThat(operations.api().get("/admin/staff").ok().text()).doesNotContain(id.toString()).contains(ironer.id().toString());
    assertThat(owner.api().get("/admin/staff").ok().text()).contains(id.toString(), ironer.id().toString());

    // The last way in would be closed
    owner.api().put("/auth/admin/staff/" + owner.id() + "/deactivate", "reason", "Test").refused(400);
    owner.api().put("/auth/admin/staff/" + owner.id(), "fullName", owner.name(), "phone", owner.phone(), "email", owner.email(),
        "roles", List.of("ironer"), "active", true, "reason", "Test").refused(400);
  }

  @Test
  void anOwnersPhoneThatLiesAboutMakesNoAdmin() {
    var owner = staff(UserRole.owner);
    var ironer = staff(UserRole.ironer);
    var other = staff(UserRole.accounts_admin);
    for (String typed : new String[] {null, "Wrong-pass-1"}) {
      owner.api().post("/auth/admin/create-staff", "fullName", "Thief", "phone", newPhone(), "password", PASSWORD, "roles", List.of("owner"),
          "ownPassword", typed).refused(400);
      owner.api().put("/auth/admin/staff/" + ironer.id(), "fullName", ironer.name(), "phone", ironer.phone(), "roles", List.of("owner"),
          "active", true, "reason", "Test", "ownPassword", typed).refused(400);
      owner.api().put("/auth/admin/staff/" + owner.id(), "fullName", owner.name(), "phone", newPhone(), "roles", List.of("owner"),
          "active", true, "reason", "Test", "ownPassword", typed).refused(400);
      owner.api().put("/auth/admin/staff/" + other.id() + "/reset-password", "newPassword", "Thiefs-pass-1", "reason", "Test",
          "ownPassword", typed).refused(400);
    }
    // U18: "Please type your own password" to somebody who has just typed it
    assertThat(owner.api().put("/auth/admin/staff/" + other.id() + "/reset-password", "newPassword", "Other-pass-1", "reason", "Test", "ownPassword", "Wrong-pass-1")
        .refused(400).text("$.detail")).contains("password is wrong");
    owner.api().put("/auth/admin/staff/" + ironer.id(), "fullName", ironer.name(), "phone", ironer.phone(), "roles", List.of("operations_admin"),
        "active", true, "reason", "New work", "ownPassword", PASSWORD).ok();
    owner.api().put("/auth/admin/staff/" + other.id() + "/reset-password", "newPassword", "Other-pass-1", "reason", "Forgot it",
        "ownPassword", PASSWORD).ok();
    owner.api().put("/auth/admin/staff/" + other.id() + "/deactivate", "reason", "Left").ok(); // stopping somebody is quick
    owner.api().put("/auth/admin/staff/" + other.id() + "/activate", "reason", "Came back").refused(400);
    owner.api().put("/auth/admin/staff/" + other.id() + "/activate", "reason", "Came back", "ownPassword", PASSWORD).ok();
  }

  /** No customer waits for a man who does not come any more. */
  @Test
  void theVisitsOfADeliveryManWhoLeavesGoBackToTheOffice() {
    var shop = shop();
    var operations = shop.operations();
    var leaves = staff(UserRole.delivery_man);
    var customer = customer();
    UUID waits = shop.book(customer, shop.item(1, "Shirt", "Iron"));
    UUID onTheWay = shop.packed(customer(), shop.item(1, "Shirt", "Iron"));
    shop.give(shop.pickup(waits), leaves).ok();
    shop.give(shop.wayBack(onTheWay), leaves).ok();
    shop.handOut(onTheWay, 60).ok();
    operations.api().put("/auth/admin/staff/" + leaves.id() + "/deactivate", "reason", "Left the shop").ok();

    var seen = shop.seenBy(customer, waits);
    assertThat(seen.text("$.pickup.deliveryMan")).isNull();
    assertThat(seen.text("$.pickup.state")).isEqualTo("open");
    assertThat(seen.text("$.status")).isEqualTo("booked");
    // He has this parcel in his hands, so it stays his until it is back
    assertThat(shop.seenByOffice(onTheWay).text("$.delivery.deliveryMan")).isEqualTo(leaves.name());
    assertThat(operations.api().get("/notifications").ok().text()).contains(leaves.name() + " does not come any more: 2 visits need somebody else",
        "The parcel of " + shop.seenByOffice(onTheWay).text("$.orderNumber") + " is still with him");
    assertThat(db.queryForObject("select reason from change_log where subject = 'stop' and subject_id = ? and what = 'delivery_man' order by id desc limit 1", String.class,
        shop.pickup(waits).toString())).isEqualTo("Left the shop");
    shop.give(shop.pickup(waits), shop.otherDelivery()).ok();
    shop.packer().api().post("/shop/orders/" + onTheWay + "/take-back", "bagCount", 1).ok();
    shop.give(shop.wayBack(onTheWay), shop.otherDelivery()).ok();
  }

  @Test
  void theOwnerReadsWhoChangedAnAccountAndWhereItWasSignedIn() {
    var ironer = staff(UserRole.ironer);
    var operations = shop().operations();
    operations.api().put("/auth/admin/staff/" + ironer.id(), "fullName", ironer.name(), "phone", ironer.phone(), "email", ironer.email(),
        "roles", List.of("packer"), "active", true, "reason", "Better at packing").ok();
    operations.api().put("/auth/admin/staff/" + ironer.id() + "/deactivate", "reason", "Left the shop").ok();

    var history = shop().owner().api().get("/auth/admin/staff/" + ironer.id() + "/history").ok();
    assertThat(history.<List<String>>read("$.changes[*].what")).containsExactly("active", "role");
    assertThat(history.<List<String>>read("$.changes[*].changedBy")).containsOnly(operations.name());
    assertThat(history.<List<String>>read("$.changes[*].reason")).containsExactly("Left the shop", "Better at packing");
    assertThat(history.text("$.changes[1].oldValue")).isEqualTo("ironer");
    assertThat(history.<List<String>>read("$.signIns[*].endReason")).containsExactly("switched_off");
    assertThat(history.text("$.signIns[0].lastUsedAt")).isNotNull();
    shop().owner().api().get("/auth/admin/staff/" + customer().id() + "/history").refused(404);
  }

  @Test
  void aWasherIsOnlyANameUntilThereIsAPassword() {
    var admin = shop().operations().api();
    UUID id = admin.post("/auth/admin/create-staff", "fullName", "Washer without a phone", "roles", List.of("washer")).ok().id();
    var password = "/auth/admin/staff/" + id + "/reset-password";
    admin.put(password, "newPassword", PASSWORD, "reason", "Test").refused(400); // nothing to sign in with
    admin.put("/auth/admin/staff/" + id, "fullName", "Now an ironer", "roles", List.of("ironer"), "active", true, "reason", "Test").refused(400);
    String phone = newPhone();
    admin.put("/auth/admin/staff/" + id, "fullName", "Washer with a phone", "phone", phone, "roles", List.of("washer"), "active", true, "reason", "Wants a screen").ok();
    visitor().post("/auth/login", "login", phone, "password", PASSWORD).refused(401);
    admin.put(password, "newPassword", PASSWORD, "reason", "First sign-in").ok();
    signedIn(phone, PASSWORD).get("/shop/washing").ok();
    admin.put("/auth/admin/staff/" + id, "fullName", "Washer with a phone", "roles", List.of("washer"), "active", true, "reason", "Test").refused(400); // the number is needed now

    String other = newPhone();
    admin.post("/auth/admin/create-staff", "fullName", "Second washer", "password", PASSWORD, "roles", List.of("washer")).refused(400);
    admin.post("/auth/admin/create-staff", "fullName", "Second washer", "phone", other, "password", PASSWORD, "roles", List.of("washer")).ok();
    signedIn(other, PASSWORD).get("/shop/washing").ok();
  }

  @Test
  void everyChangeOfAnAccountStaysInTheHistoryWithNameAndReason() {
    var operations = shop().operations();
    String phone = newPhone();
    UUID id = operations.api().post("/auth/admin/create-staff", "fullName", "Private Name", "phone", phone, "password", PASSWORD,
        "roles", List.of("ironer")).ok().id();
    operations.api().put("/auth/admin/staff/" + id, "fullName", "Other Name", "phone", newPhone(), "roles", List.of("packer"), "active", false,
        "reason", "Moved to packing, starts later").ok();
    var history = db.queryForList("select * from change_log where subject_id = ? order by id", id.toString());
    assertThat(history).extracting(entry -> entry.get("what")).containsExactly("created", "name", "phone", "role", "active");
    assertThat(history).allSatisfy(entry -> {
      assertThat(entry.get("changed_by")).isEqualTo(operations.id());
      assertThat(entry.get("actor_role")).isEqualTo("operations_admin");
      assertThat(entry.toString()).doesNotContain("Private Name", "Other Name", phone);
    });
    assertThat(history.get(3)).containsEntry("old_value", "ironer").containsEntry("new_value", "packer")
        .containsEntry("reason", "Moved to packing, starts later");
    assertThatThrownBy(() -> db.update("update change_log set reason = 'other' where subject_id = ?", id.toString()))
        .hasMessageContaining("cannot be changed");
  }

  @Test
  void theOperationsAdminSeesTheWorkAndNotTheMoney() {
    var shop = shop();
    shop.book(customer(), shop.item(1, "Shirt", "Iron"));
    var forOperations = shop.operations().api().get("/admin/reports/summary?window=7").ok();
    assertThat(forOperations.<Integer>read("$.orderCount")).isPositive();
    assertThat(forOperations.text("$.grossRevenue")).isNull();
    assertThat(forOperations.text("$.averageOrderValue")).isNull();
    assertThat(shop.accounts().api().get("/admin/reports/summary?window=7").ok().text("$.averageOrderValue")).isNotNull();
  }

  @Test
  void theOfficeFindsOrdersCustomersAndNumbers() {
    var shop = shop();
    var admin = shop.operations().api();
    var customer = customer();
    UUID order = shop.book(customer, shop.item(2, "Shirt", "Iron"));
    UUID cancelled = shop.book(customer, shop.item(2, "Shirt", "Iron"));
    admin.put("/orders/" + cancelled + "/cancel", "reason", "Called us").ok();
    String number = shop.seenBy(customer, order).text("$.orderNumber");
    for (String words : List.of(number, number.substring(5).toLowerCase(), customer.phone().substring(4), customer.name().toUpperCase().replace(" ", "%20"), customer.email())) {
      assertThat(admin.get("/orders/search?q=" + words).ok().text()).contains(order.toString());
      assertThat(admin.get("/orders/search?status=booked&status=pickup_planned&q=" + words).ok().text()).contains(order.toString()).doesNotContain(cancelled.toString());
    }
    // The end of a number first, although a newer order has the same digits in the name or the phone number of its customer
    String end = number.substring(number.length() - 4);
    var other = customer();
    db.update("update users set full_name = ? where id = ?", "House " + end, other.id());
    UUID newer = shop.book(other, shop.item(1, "Shirt", "Iron"));
    var found = admin.get("/orders/search?q=" + end).ok();
    assertThat(found.text("$.content[0].id")).isEqualTo(order.toString());
    assertThat(found.<List<String>>read("$.content[*].id")).contains(newer.toString());
    // U24: as people write a number, with spaces, hyphens, Bangla digits, with +880 and without
    String phone = customer.phone().substring(4);
    for (String words : List.of("0" + phone.substring(0, 4) + "-" + phone.substring(4), "%2B880%20" + phone.substring(0, 4) + "%20" + phone.substring(4), "880" + phone,
        "0" + phone.substring(0, 4) + "%20" + phone.substring(4, 7) + "%20" + phone.substring(7),
        java.net.URLEncoder.encode(("0" + phone).chars().mapToObj(sign -> String.valueOf((char) (sign - '0' + '০'))).collect(java.util.stream.Collectors.joining()), java.nio.charset.StandardCharsets.UTF_8))) {
      assertThat(admin.get("/orders/search?q=" + words).ok().text()).as(words).contains(order.toString());
    }
    assertThat(admin.get("/orders/search?q=%25").ok().<Integer>read("$.totalElements")).isZero(); // a sign, not "everything"
    assertThat(admin.get("/orders/search?status=pickup_planned&from=" + Shop.day(0) + "&to=" + Shop.day(0) + "&minAmount=80&maxAmount=80&size=100")
        .ok().text()).contains(order.toString());
    assertThat(admin.get("/orders/search?to=" + Shop.day(-1) + "&size=100").ok().text()).doesNotContain(order.toString());
    for (String words : List.of("0" + customer.phone().substring(4), customer.phone().substring(6), customer.name().replace(" ", "%20"), customer.email())) {
      assertThat(admin.get("/admin/customers?q=" + words).ok().text()).contains(customer.id().toString());
    }
    var card = admin.get("/admin/customers/" + customer.id()).ok();
    assertThat(card.<Integer>read("$.orderCount")).isEqualTo(2);
    assertThat(card.money("$.totalSpent")).isEqualByComparingTo("80"); // the cancelled one does not count
    var row = "$.content[?(@.id=='" + customer.id() + "')]";
    var list = admin.get("/admin/customers?q=" + customer.phone().substring(6)).ok();
    assertThat(list.<List<Integer>>read(row + ".orderCount")).containsExactly(2);
    assertThat(list.<List<Double>>read(row + ".totalSpent")).containsExactly(80.0);
    var report = admin.get("/admin/reports/summary?window=7").ok();
    assertThat(report.<Integer>read("$.orderCount")).isPositive();
    assertThat(report.<List<String>>read("$.topServices[*].name")).contains("Iron");
    assertThat(report.<Integer>read("$.daily.length()")).isEqualTo(7);
    assertThat(report.<Integer>read("$.daily[6].orders")).isPositive();
    assertThat(admin.get("/admin/audit/order-tracking").ok().<Integer>read("$.length()")).isPositive();
  }

  /** The bell speaks the language of the page. The account can still have the other one. */
  @Test
  void aMessageIsThereInBothLanguages() {
    var shop = shop();
    var customer = customer();
    shop.accounts().api().post("/admin/notifications/broadcast", "title", "Closed on Friday", "body", "Eid holiday", "role", "customer").ok();
    String number = shop.seenByOffice(shop.book(customer, shop.item(2, "Shirt", "Iron"))).text("$.orderNumber");
    var english = customer.api().get("/notifications").ok().text();
    var bangla = customer.api().get("/notifications?language=bn").ok().text();
    assertThat(english).contains(number, " am – ", "BDT ", "Closed on Friday").doesNotContain("টাকা");
    assertThat(bangla).contains(number, "টা – ", " টাকা", "Closed on Friday").doesNotContain("BDT ", " am – ");
    customer.api().put("/users/me/language", "language", "bn").ok();
    assertThat(customer.api().get("/notifications").ok().text()).isEqualTo(bangla);
    assertThat(customer.api().get("/notifications?language=en").ok().text()).isEqualTo(english);
  }

  @Test
  void newsGoesToEverybodyOrToOneRole() {
    var shop = shop();
    var customer = customer();
    shop.accounts().api().post("/admin/notifications/broadcast", "title", "Closed on Friday", "body", "Eid holiday", "role", "customer").ok();
    var messages = customer.api().get("/notifications").ok();
    assertThat(messages.text()).contains("Closed on Friday");
    assertThat(shop.shiftLead().api().get("/notifications").ok().text()).doesNotContain("Closed on Friday");
    String id = messages.<List<String>>read("$[?(@.title=='Closed on Friday')].id").get(0);
    assertThat(customer.api().put("/notifications/" + id + "/read").ok().<Boolean>read("$.read")).isTrue();
    customer().api().put("/notifications/" + id + "/read").refused(404);
    customer.api().put("/notifications/read-all").ok();
    assertThat(customer.api().get("/notifications").ok().<List<Object>>read("$[?(@.read==false)]")).isEmpty();
    customer.api().post("/admin/notifications/broadcast", "title", "x", "body", "y").refused(403);
  }
}
