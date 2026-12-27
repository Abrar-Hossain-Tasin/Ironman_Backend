package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.support.Person;
import com.ironman.support.Outbox;
import com.ironman.support.Shop;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Orders by phone, the search in the history, and customers who delete their account. */
class LeavingTest extends ApiTest {

  @Test
  void theOfficeBooksForSomebodyWhoCalls() {
    var shop = shop();
    var office = shop.operations().api();
    String phone = newPhone();
    UUID caller = office.post("/admin/customers", "fullName", "Kamal by phone", "phone", "0" + phone.substring(4)).ok().id();
    assertThat(office.get("/admin/customers?q=0" + phone.substring(4)).ok().text("$.content[0].id")).isEqualTo(caller.toString());
    office.post("/admin/customers", "fullName", "The same again", "phone", phone).refused(400);
    office.post("/admin/customers", "fullName", "Not a number", "phone", "123").refused(400);

    UUID address = office.post("/admin/customers/" + caller + "/addresses", "label", "Home", "addressLine1", "House 9", "areaId", shop.area(),
        "city", "Dhaka", "contactWay", "call", "people", List.of(), "defaultAddress", true).ok().id();
    var items = List.of(shop.item(2, "Shirt", "Iron"));
    var quote = office.post("/admin/customers/" + caller + "/quote", "items", items).ok();
    var order = office.post("/admin/customers/" + caller + "/orders", "pickupAddressId", address, "deliveryAddressId", address, "pickupDay", Shop.day(2),
        "pickupWindowId", 1, "returnDay", Shop.day(6), "returnWindowId", 2, "paymentMethod", "cod", "items", items, "total", quote.money("$.total")).ok();
    assertThat(order.text("$.customer.fullName")).isEqualTo("Kamal by phone");
    waitUntil(() -> !copies(phone).isEmpty());
    assertThat(copies(phone)).singleElement().satisfies(copy -> assertThat(copy).contains(order.text("$.orderNumber"), "80", "2"));
    var history = office.get("/admin/orders/" + order.id() + "/history").ok();
    assertThat(history.text("$[0].what")).isEqualTo("booked");
    assertThat(history.text("$[0].by")).isEqualTo(shop.operations().name());

    // Another customer's address is not for this one, and staff cannot be booked for
    office.post("/admin/customers/" + caller + "/orders", "pickupAddressId", shop.address(customer()), "deliveryAddressId", address, "pickupDay", Shop.day(2),
        "pickupWindowId", 1, "returnDay", Shop.day(6), "returnWindowId", 2, "items", items, "total", quote.money("$.total")).refused(404);
    office.post("/admin/customers/" + shop.delivery().id() + "/quote", "items", items).refused(404);

    // Later the customer signs up with the code, and finds the order
    var api = visitor();
    var signedUp = api.post("/auth/register", "fullName", "Kamal Uddin", "phone", phone, "code", phoneCode(phone), "password", PASSWORD, "language", "bn").ok();
    assertThat(signedUp.text("$.user.id")).isEqualTo(caller.toString());
  }

  private List<String> copies(String phone) {
    return outbox.smsTo(phone).stream().map(Outbox.Sms::text).filter(text -> text.contains("order IRM") || text.contains("অর্ডার IRM")).toList();
  }

  @Test
  void aChangeIsFoundByItsWords() {
    var shop = shop();
    var accounts = shop.accounts().api();
    var customer = customer();
    UUID order = shop.book(customer, shop.item(1, "Shirt", "Iron"));
    String number = shop.seenByOffice(order).text("$.orderNumber");
    String days = "/admin/history?from=" + Shop.day(0) + "&to=" + Shop.day(0);
    var found = accounts.get(days + "&q=" + number).ok();
    assertThat(found.text("$.entries[0].orderNumber")).isEqualTo(number);
    assertThat(found.text("$.entries[*].by")).contains(customer.name());
    // % is a sign like any other
    assertThat(accounts.get(days + "&q=%25nothing%25").ok().text("$.total")).isEqualTo("0");
    accounts.get("/admin/history?from=" + Shop.day(0) + "&to=" + Shop.day(-1)).refused(400);

    // Who changed an account is only for the owner
    assertThat(accounts.get(days + "&subject=account").ok().text("$.total")).isEqualTo("0");
    String phone = newPhone();
    shop.operations().api().post("/admin/customers", "fullName", "Caller " + phone.substring(8), "phone", phone).ok();
    var forOwner = shop.owner().api().get(days + "&subject=account&q=" + phone.substring(8)).ok();
    assertThat(forOwner.text("$.entries[0].what")).isEqualTo("created");
    accounts.get("/admin/orders/" + order + "/history").ok();
    customer.api().get("/admin/orders/" + order + "/history").refused(403);
  }

  @Test
  void whoLeavesTakesNamePhoneAndAddressAlong() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.deliveredOrder(customer);
    customer.api().post("/orders/" + order + "/review", "overallRating", 4, "comment", "My name is in here").ok();
    customer.api().post("/users/me/delete", "password", "not the password").refused(400);
    var refused = customer.api().post("/users/me/delete", "password", PASSWORD).refused(409);
    assertThat(refused.text("$.rule")).isEqualTo("customer_has_open_order");

    db.update("update orders set delivered_at = delivered_at - interval '3 days' where id = ?", order);
    db.update("update orders set status = 'closed', closed_at = now() where id = ?", order);
    customer.api().post("/users/me/delete", "password", PASSWORD).ok();
    customer.api().get("/users/me").refused(401);
    visitor().post("/auth/login", "login", customer.phone(), "password", PASSWORD).refused(401);

    assertThat(db.queryForObject("select full_name || coalesce(phone, '') || coalesce(email, '') from users where id = ?", String.class, customer.id())).isEqualTo("-");
    assertThat(db.queryForObject("select count(*) from addresses where user_id = ?", Integer.class, customer.id())).isZero();
    assertThat(db.queryForObject("select count(*) from stops where order_id = ? and (contact_name <> '-' or contact_phone is not null or address_line1 <> '-' or people <> '{}')",
        Integer.class, order)).isZero();
    assertThat(db.queryForObject("select comment from order_reviews where order_id = ?", String.class, order)).isNull();
    // The money stays
    assertThat(db.queryForObject("select count(*) from payments where order_id = ? and paid_by_name = '-'", Integer.class, order)).isPositive();
    assertThat(shop.seenByOffice(order).text("$.customer.fullName")).isEqualTo("-");

    // The number is free again
    visitor().post("/auth/register", "fullName", "Somebody new", "phone", customer.phone(), "code", phoneCode(customer.phone()), "password", PASSWORD).ok();
  }
}
