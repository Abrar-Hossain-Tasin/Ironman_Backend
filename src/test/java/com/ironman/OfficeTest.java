package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.support.Shop;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OfficeTest extends ApiTest {

  @Test
  void aNewPriceCountsFromNowOnAndZeroIsNoPrice() {
    var shop = shop();
    var admin = shop.admin().api();
    UUID jacket = shop.clothing("Jacket");
    UUID steam = shop.service("Steam");
    for (Object wrong : new Object[] {0, -5, null}) {
      admin.post("/admin/pricing", "serviceCategoryId", steam, "clothingTypeId", jacket, "price", wrong).refused(400);
    }
    UUID price = admin.post("/admin/pricing", "serviceCategoryId", steam, "clothingTypeId", jacket, "price", 95).ok().id();
    assertThat(visitor().get("/services/pricing/" + steam + "/" + jacket).ok().money("$.price")).isEqualByComparingTo("95");
    assertThat(admin.get("/admin/pricing/history").ok().text()).contains(price.toString());
    admin.delete("/admin/pricing/" + price).ok();
    visitor().get("/services/pricing/" + steam + "/" + jacket).refused(404);
    shop.tryToBook(customer(), null, shop.item(1, "Jacket", "Steam")).refused(400);
  }

  @Test
  void aCouponLowersThePriceAndEndsAfterItsUses() {
    var shop = shop();
    var admin = shop.admin().api();
    UUID coupon = admin.post("/admin/coupons", "code", "TENOFF", "description", "Ten percent", "discountType", "percent",
        "discountValue", 10, "minOrderAmount", 50, "maxUses", 5, "maxUsesPerUser", 1, "active", true).ok().id();
    var customer = customer();
    assertThat(customer.api().get("/coupons/active").ok().text()).contains("TENOFF");
    shop.tryToBook(customer, "TENOFF", shop.item(1, "Shirt", "Iron")).refused(400); // too small
    var order = shop.tryToBook(customer, "tenoff", shop.item(5, "Shirt", "Iron")).ok();
    assertThat(order.money("$.totalAmount")).isEqualByComparingTo("90");
    shop.tryToBook(customer, "TENOFF", shop.item(5, "Shirt", "Iron")).refused(400); // once for each person
    admin.put("/admin/coupons/" + coupon, "code", "TENOFF", "discountType", "fixed", "discountValue", 30, "minOrderAmount", 0,
        "maxUsesPerUser", 1, "active", true).ok();
    assertThat(shop.tryToBook(customer(), "TENOFF", shop.item(5, "Shirt", "Iron")).ok().money("$.totalAmount")).isEqualByComparingTo("70");
    admin.delete("/admin/coupons/" + coupon).ok();
    shop.tryToBook(customer(), "TENOFF", shop.item(5, "Shirt", "Iron")).refused(400);
    assertThat(admin.get("/admin/coupons").ok().text()).contains("TENOFF");
  }

  @Test
  void onlyAnAdminMakesAndChangesStaffAccounts() {
    var admin = shop().admin().api();
    Object[] account = {"fullName", "New Person", "email", "new.person@test.local", "phone", "01812345678", "password", PASSWORD, "role", "iron_man"};
    customer().api().post("/auth/admin/create-staff", account).refused(403);
    visitor().post("/auth/admin/create-staff", account).refused(403);
    UUID id = admin.post("/auth/admin/create-staff", account).ok().id();
    admin.post("/auth/admin/create-staff", account).refused(400);
    visitor().post("/auth/login", "email", "new.person@test.local", "password", PASSWORD).ok();
    admin.put("/auth/admin/staff/" + id, "fullName", "New Person", "email", "new.person@test.local", "phone", "01812345678",
        "role", "wash_man", "active", true).ok();
    assertThat(admin.get("/admin/staff?role=wash_man").ok().text()).contains(id.toString());
    admin.put("/auth/admin/staff/" + id + "/reset-password", "newPassword", "Other-pass-1").ok();
    visitor().post("/auth/login", "email", "new.person@test.local", "password", PASSWORD).refused(401);
    admin.delete("/auth/admin/staff/" + id).ok();
    visitor().post("/auth/login", "email", "new.person@test.local", "password", "Other-pass-1").refused(401);
    admin.put("/auth/admin/staff/" + id + "/activate").ok();
    visitor().post("/auth/login", "email", "new.person@test.local", "password", "Other-pass-1").ok();
  }

  @Test
  void theOfficeFindsOrdersCustomersAndNumbers() {
    var shop = shop();
    var admin = shop.admin().api();
    var customer = customer();
    UUID order = shop.deliveredOrder(customer);
    assertThat(admin.get("/admin/orders?status=delivered").ok().text()).contains(order.toString());
    assertThat(admin.get("/orders/search?status=delivered&from=" + Shop.day(-1) + "&minAmount=40&size=100").ok().text()).contains(order.toString());
    assertThat(admin.get("/admin/customers?q=" + customer.phone()).ok().text()).contains(customer.id().toString());
    var card = admin.get("/admin/customers/" + customer.id()).ok();
    assertThat(card.<Integer>read("$.orderCount")).isEqualTo(1);
    assertThat(card.money("$.totalSpent")).isEqualByComparingTo("40");
    assertThat(admin.get("/admin/reports/summary?window=7").ok().<Integer>read("$.orderCount")).isPositive();
    assertThat(admin.get("/admin/assignments").ok().text()).contains(order.toString());
    assertThat(admin.get("/admin/audit/order-tracking").ok().<Integer>read("$.length()")).isPositive();
  }

  @Test
  void newsGoesToEverybodyOrToOneRole() {
    var shop = shop();
    var customer = customer();
    shop.admin().api().post("/admin/notifications/broadcast", "title", "Closed on Friday", "body", "Eid holiday", "role", "customer").ok();
    var messages = customer.api().get("/notifications").ok();
    assertThat(messages.text()).contains("Closed on Friday");
    assertThat(shop.washer().api().get("/notifications").ok().text()).doesNotContain("Closed on Friday");
    String id = messages.<List<String>>read("$[?(@.title=='Closed on Friday')].id").get(0);
    assertThat(customer.api().put("/notifications/" + id + "/read").ok().<Boolean>read("$.read")).isTrue();
    customer().api().put("/notifications/" + id + "/read").refused(404);
    customer.api().put("/notifications/read-all").ok();
    assertThat(customer.api().get("/notifications").ok().<List<Object>>read("$[?(@.read==false)]")).isEmpty();
    customer.api().post("/admin/notifications/broadcast", "title", "x", "body", "y").refused(403);
  }
}
