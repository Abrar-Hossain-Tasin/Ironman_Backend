package com.ironman.support;

import com.ironman.support.Api.Answer;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/** The people of the shop and the steps of an order. When the steps change, only this class has to follow. */
public record Shop(Person owner, Person operations, Person accounts, Person delivery, Person otherDelivery, Person shiftLead,
                   Person stainExpert, Person ironer, Person packer, UUID area) {
  private static final AtomicInteger BOOKINGS = new AtomicInteger();

  /** The shop's days, not the ones of the computer that runs the tests. */
  public static String day(int fromToday) {
    return LocalDate.now(ZoneId.of("Asia/Dhaka")).plusDays(fromToday).toString();
  }

  public Map<String, Object> item(int quantity, String clothing, String service) {
    return item(quantity, clothing, service, "fold", null);
  }

  public Map<String, Object> item(int quantity, String clothing, String service, String finish, String notes) {
    return Api.fields("clothingTypeId", clothing(clothing), "serviceCategoryId", service(service), "quantity", quantity,
        "finish", finish, "notes", notes);
  }

  public UUID clothing(String name) {
    return named("/services/clothing-types", name);
  }

  public UUID service(String name) {
    return named("/services/categories", name);
  }

  private UUID named(String path, String name) {
    List<String> ids = operations.api().get(path).ok().read("$[?(@.name=='" + name + "')].id");
    return UUID.fromString(ids.get(0));
  }

  public UUID address(Person customer) {
    return addressIn(area, customer);
  }

  public UUID addressIn(UUID area, Person customer) {
    return customer.api().post("/users/me/addresses", "label", "Home", "addressLine1", "House 7, Road 3", "areaId", area,
        "city", "Dhaka", "contactWay", "no_bell", "people", List.of("Neighbour Mina"), "defaultAddress", true).ok().id();
  }

  /** When and where. Windows 1 to 4 have room for all tests, window 5 has very little. */
  public record Visits(UUID address, String pickupDay, int pickupWindow, String returnDay, int returnWindow) {}

  /** Asks for the price and books for it. Gives the answer, whatever it is. */
  @SafeVarargs
  public final Answer tryToBook(Person customer, String coupon, Visits visits, Map<String, Object>... items) {
    var quote = customer.api().post("/orders/quote", "items", Arrays.asList(items), "couponCode", coupon);
    if (quote.status() != 200) {
      return quote;
    }
    return customer.api().post("/orders", "pickupAddressId", visits.address(), "deliveryAddressId", visits.address(),
        "pickupDay", visits.pickupDay(), "pickupWindowId", visits.pickupWindow(),
        "returnDay", visits.returnDay(), "returnWindowId", visits.returnWindow(),
        "paymentMethod", "cod", "couponCode", coupon, "items", Arrays.asList(items), "total", quote.money("$.total"));
  }

  /** Any day with room. */
  @SafeVarargs
  public final Answer tryToBook(Person customer, String coupon, Map<String, Object>... items) {
    int day = 1 + BOOKINGS.getAndIncrement() % 10;
    return tryToBook(customer, coupon, new Visits(address(customer), day(day), 1, day(day + 4), 2), items);
  }

  @SafeVarargs
  public final UUID book(Person customer, Map<String, Object>... items) {
    return tryToBook(customer, null, items).ok().id();
  }

  /** Gives a visit to somebody, as the office. */
  public Answer give(UUID stop, Person deliveryMan) {
    return operations.api().put("/admin/stops/delivery-man", "stopIds", List.of(stop.toString()), "deliveryManId", deliveryMan.id(),
        "reason", "Test");
  }

  /** What the customer sees of the order. */
  public Answer seenBy(Person customer, UUID order) {
    return customer.api().get("/orders/" + order).ok();
  }
}
