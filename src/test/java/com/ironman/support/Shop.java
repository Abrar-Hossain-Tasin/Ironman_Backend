package com.ironman.support;

import com.ironman.support.Api.Answer;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The people of the shop and the steps of an order. When the steps change, only this class has to follow. */
public record Shop(Person owner, Person operations, Person accounts, Person delivery, Person otherDelivery, Person shiftLead,
                   Person stainExpert, Person ironer, UUID area) {

  public static String day(int fromToday) {
    return LocalDate.now().plusDays(fromToday).toString();
  }

  public Map<String, Object> item(int quantity, String clothing, String service) {
    return Api.fields("clothingTypeId", clothing(clothing), "serviceCategoryId", service(service), "quantity", quantity);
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
    return customer.api().post("/users/me/addresses", "label", "Home", "addressLine1", "House 7, Road 3", "areaId", area,
        "city", "Dhaka", "defaultAddress", true).ok().id();
  }

  /** Asks for an order and gives the answer, whatever it is. */
  @SafeVarargs
  public final Answer tryToBook(Person customer, String coupon, Map<String, Object>... items) {
    UUID address = address(customer);
    // One at a time: today two bookings in the same moment can get the same number, and one is refused.
    synchronized (Shop.class) {
      return customer.api().post("/orders", "pickupAddressId", address, "deliveryAddressId", address,
          "preferredPickupDate", day(1), "preferredPickupTimeSlot", "10:00-12:00",
          "preferredDeliveryDate", day(3), "preferredDeliveryTimeSlot", "14:00-16:00",
          "paymentMethod", "cod", "couponCode", coupon, "items", Arrays.asList(items));
    }
  }

  @SafeVarargs
  public final UUID book(Person customer, Map<String, Object>... items) {
    return tryToBook(customer, null, items).ok().id();
  }

  public Answer status(UUID order, String status) {
    return operations.api().put("/admin/orders/" + order + "/status", "status", status, "reason", "Test");
  }

  public Answer assign(UUID order, Person person, String task) {
    return operations.api().post("/admin/orders/" + order + "/assign", "assignedTo", person.id(), "assignmentType", task);
  }

  /** Confirmed, and the delivery man is on the way. Gives the task. */
  public UUID onTheWayToCollect(UUID order) {
    status(order, "confirmed").ok();
    UUID task = assign(order, delivery, "pickup").ok().id();
    delivery.api().put("/delivery/assignments/" + task + "/accept").ok();
    delivery.api().put("/delivery/assignments/" + task + "/start").ok();
    return task;
  }

  public void collect(UUID order) {
    delivery.api().put("/delivery/assignments/" + onTheWayToCollect(order) + "/complete").ok();
  }

  public void work(UUID order, Person person, String task) {
    UUID work = assign(order, person, task).ok().id();
    person.api().put("/worker/assignments/" + work + "/start").ok();
    person.api().put("/worker/assignments/" + work + "/complete").ok();
  }

  /** Ready, and the delivery man is on the way with it. Gives the task. */
  public UUID onTheWayToDeliver(UUID order) {
    status(order, "ready").ok();
    UUID task = assign(order, delivery, "delivery").ok().id();
    delivery.api().put("/delivery/assignments/" + task + "/accept").ok();
    delivery.api().put("/delivery/assignments/" + task + "/start").ok();
    return task;
  }

  public void deliver(UUID order) {
    delivery.api().put("/delivery/assignments/" + onTheWayToDeliver(order) + "/complete").ok();
  }

  /** Two shirts, ironed and brought back, not paid yet: 40 taka. */
  public UUID deliveredOrder(Person customer) {
    UUID order = book(customer, item(2, "Shirt", "Iron"));
    collect(order);
    work(order, ironer, "iron");
    deliver(order);
    return order;
  }

  /** What the customer sees of the order. */
  public Answer seenBy(Person customer, UUID order) {
    return customer.api().get("/orders/" + order).ok();
  }
}
