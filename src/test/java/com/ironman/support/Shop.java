package com.ironman.support;

import com.ironman.support.Api.Answer;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

/** The people of the shop and the steps of an order. When the steps change, only this class has to follow. */
public record Shop(Person owner, Person operations, Person accounts, Person delivery, Person otherDelivery, Person shiftLead,
                   Person stainExpert, Person ironer, Person packer, UUID area) {
  private static final AtomicInteger BOOKINGS = new AtomicInteger();
  private static final AtomicInteger BAGS = new AtomicInteger(100);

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
    var quote = customer.api().post("/orders/quote", "items", Arrays.asList(items), "couponCode", coupon, "sameDay", visits.pickupDay().equals(visits.returnDay()));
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

  /** A tap on a phone, so many minutes ago. */
  public static Map<String, Object> tap(int minutesAgo) {
    var now = Instant.now();
    return Api.fields("id", UUID.randomUUID(), "doneAt", now.minusSeconds(60L * minutesAgo), "sentAt", now);
  }

  public UUID pickup(UUID order) {
    return UUID.fromString(operations.api().get("/orders/" + order).ok().text("$.pickup.id"));
  }

  /** What a delivery man sends when both sides have agreed: so many pieces of each line. */
  public Map<String, Object> count(UUID order, Number total, int... counted) {
    List<String> items = operations.api().get("/orders/" + order).ok().read("$.items[*].id");
    var lines = IntStream.range(0, counted.length).mapToObj(n -> Api.fields("itemId", items.get(n), "quantity", counted[n])).toList();
    return Api.fields("tap", tap(0), "lines", lines, "total", total, "agreedName", "Neighbour Mina", "agreedHow", "phone",
        "bagNumber", "T" + BAGS.incrementAndGet(), "bagCount", 1, "latitude", 23.75, "longitude", 90.39);
  }

  /** The shift lead takes the bag of this order from the delivery man. */
  public Answer receive(UUID order) {
    return shiftLead.api().post("/shop/bags/" + operations.api().get("/orders/" + order).ok().text("$.bagNumber") + "/receive");
  }

  /** Books, and brings the clothes into the shop. All of them were handed over. */
  @SafeVarargs
  public final UUID inTheShop(Person customer, Map<String, Object>... items) {
    UUID order = book(customer, items);
    int[] all = Arrays.stream(items).mapToInt(item -> (int) item.get("quantity")).toArray();
    delivery.api().post("/delivery/stops/" + pickup(order) + "/count", count(order, seenByOffice(order).money("$.totalAmount"), all)).ok();
    receive(order).ok();
    return order;
  }

  /** The shift lead opens the bag and counts again. */
  public Answer open(UUID order, int... counted) {
    List<String> items = seenByOffice(order).read("$.items[*].id");
    return shiftLead.api().post("/shop/orders/" + order + "/pieces", "lines",
        IntStream.range(0, counted.length).mapToObj(n -> Api.fields("itemId", items.get(n), "quantity", counted[n])).toList());
  }

  /** "laundry" or "dry_cleaning" of this order. */
  public UUID part(UUID order, String kind) {
    List<String> ids = seenByOffice(order).read("$.parts[?(@.kind=='" + kind + "')].id");
    return UUID.fromString(ids.get(0));
  }

  /** One tap on the board. */
  public Answer next(UUID part, String from) {
    return shiftLead.api().post("/shop/parts/" + part + "/next", "from", from, "ironerId", ironer.id());
  }

  /** All pieces of this part are at the packer, and good. */
  public Answer ready(UUID part) {
    return check(packer, part, true, 0);
  }

  /** @param without so many have not arrived */
  public Answer check(Person who, UUID part, boolean ready, int without) {
    List<String> pieces = who.api().get("/shop/checks").ok().read("$[*].parts[?(@.id=='" + part + "')].lines[*].pieces[?(@.mark != 'missing' && @.mark != 'lost')].id");
    return who.api().post("/shop/parts/" + part + "/check", "arrived", pieces.subList(0, pieces.size() - without), "ready", ready);
  }

  /** Books, collects, opens, washes, irons and checks. The parcel stands in the shop. */
  @SafeVarargs
  public final UUID packed(Person customer, Map<String, Object>... items) {
    UUID order = inTheShop(customer, items);
    open(order, Arrays.stream(items).mapToInt(item -> (int) item.get("quantity")).toArray()).ok();
    pack(order);
    return order;
  }

  /** Every part of an opened order goes on until the packer has said that it is ready. */
  public void pack(UUID order) {
    List<String> parts = seenByOffice(order).read("$.parts[*].id");
    for (String part : parts) {
      String step = step(order, part);
      while (!step.equals("final_check") && !step.equals("ready")) {
        next(UUID.fromString(part), step).ok();
        step = step(order, part);
      }
      if (step.equals("final_check")) {
        ready(UUID.fromString(part)).ok();
      }
    }
  }

  private String step(UUID order, String part) {
    List<String> steps = seenByOffice(order).read("$.parts[?(@.id=='" + part + "')].step");
    return steps.get(0);
  }

  public UUID wayBack(UUID order) {
    return UUID.fromString(seenByOffice(order).text("$.delivery.id"));
  }

  /** The packer gives the parcel to the delivery man, and both have read this amount. */
  public Answer handOut(UUID order, Number due) {
    return packer.api().post("/shop/orders/" + order + "/hand-out", "due", due, "bagCount", 1);
  }

  /** At the door of the customer. */
  public Answer handOver(UUID order, Number due, Number cash, Number bkash, String transactionId) {
    return delivery.api().post("/delivery/stops/" + wayBack(order) + "/handover", "tap", tap(0), "due", due, "cash", cash, "bkash", bkash,
        "transactionId", transactionId, "receivedBy", "Neighbour Mina", "latitude", 23.75, "longitude", 90.39);
  }

  /** One ironed shirt, brought back and paid: 20 + 40 = 60 taka in cash. */
  public UUID deliveredOrder(Person customer) {
    UUID order = packed(customer, item(1, "Shirt", "Iron"));
    handOut(order, 60).ok();
    handOver(order, 60, 60, null, null).ok();
    return order;
  }

  public Answer seenByOffice(UUID order) {
    return operations.api().get("/orders/" + order).ok();
  }

  /** What the shift lead sees of the order, with every piece. */
  public Answer seenOnBoard(UUID order) {
    return shiftLead.api().get("/shop/orders/" + order).ok();
  }

  /** What the customer sees of the order. */
  public Answer seenBy(Person customer, UUID order) {
    return customer.api().get("/orders/" + order).ok();
  }
}
