package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.model.UserRole;
import com.ironman.support.Api;
import com.ironman.support.Person;
import com.ironman.support.Shop;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

/** The owner says which work a role has, and gives a person several roles. Every change works with the next tap. */
@Isolated // it changes what the roles of everybody may do
class RolesTest extends ApiTest {
  private static final AtomicInteger NAMES = new AtomicInteger();

  /** The other tests need the roles as the system brings them. */
  @AfterEach
  void asTheSystemBringsThem() {
    db.update("update work_roles set rights = null, is_active = true where standard is not null");
  }

  private Api.Answer newRole(Person who, String name, String... work) {
    return who.api().post("/admin/roles", "name", name, "work", List.of(work), "active", true, "ownPassword", PASSWORD);
  }

  private static String newName(String name) {
    return name + " " + NAMES.incrementAndGet();
  }

  private static String keyOf(Api.Answer roles, String name) {
    return roles.ok().<List<String>>read("$.roles[?(@.name == '" + name + "')].key").get(0);
  }

  private static UUID idOf(Api.Answer roles, String key) {
    return UUID.fromString(roles.ok().<List<String>>read("$.roles[?(@.key == '" + key + "')].id").get(0));
  }

  /** As the office saves it on the page of the staff. */
  private Api.Answer give(Person who, Person to, List<String> extra, String... roles) {
    return who.api().put("/auth/admin/staff/" + to.id(), "fullName", to.name(), "phone", to.phone(), "email", to.email(), "roles", List.of(roles),
        "extraRights", extra, "active", true, "reason", "Other work", "ownPassword", PASSWORD);
  }

  private Api.Answer change(Person who, String key, List<String> work) {
    return who.api().put("/admin/roles/" + idOf(who.api().get("/admin/roles"), key), "work", work, "active", true, "reason", "Other work", "ownPassword", PASSWORD);
  }

  private static List<String> rights(Person person) {
    return person.api().get("/users/me").ok().read("$.rights");
  }

  @Test
  void onePersonWithSeveralRolesDoesTheWorkOfAllOfThem() {
    var shop = shop();
    var person = staff(UserRole.washer);
    person.api().get("/shop/my-work").refused(403);
    person.api().get("/delivery/stops").refused(403);
    give(shop.operations(), person, List.of(), "washer", "ironer", "delivery_man").ok();

    person.api().get("/shop/washing").ok();
    person.api().get("/shop/my-work").ok();
    person.api().get("/delivery/stops").ok();
    person.api().get("/shop/checks").refused(403);
    person.api().get("/admin/staff").refused(403);
    assertThat(person.api().get("/users/me").ok().<List<String>>read("$.roles[*].key")).containsExactly("delivery_man", "ironer", "washer");

    // Everybody who gives out work can choose this person
    assertThat(shop.operations().api().get("/admin/stops").ok().text()).contains(person.id().toString());
    assertThat(shop.shiftLead().api().get("/shop/ironers").ok().text()).contains(person.id().toString());
    UUID order = shop.inTheShop(customer(), shop.item(1, "Shirt", "Iron"));
    shop.open(order, 1).ok();
    UUID later = shop.book(customer(), shop.item(1, "Shirt", "Iron"));
    shop.give(shop.pickup(later), person).ok();

    // Without the delivery the visit goes back to planning
    give(shop.operations(), person, List.of(), "washer", "ironer").ok();
    person.api().get("/delivery/stops").refused(403);
    assertThat(shop.seenByOffice(later).text("$.pickup.state")).isEqualTo("open");
    shop.give(shop.pickup(later), person).refused(400);
  }

  @Test
  void theOwnerMakesARoleAndTicksItsWork() {
    var shop = shop();
    String name = newName("Iron man");
    newRole(shop.operations(), name, "IRON").refused(403);
    var roles = newRole(shop.owner(), name, "IRON", "WASH");
    String key = keyOf(roles, name);
    newRole(shop.owner(), name.toUpperCase(), "IRON").refused(400);
    newRole(shop.owner(), "Shift lead", "IRON").refused(400);
    newRole(shop.owner(), newName("Nothing")).refused(400);
    newRole(shop.owner(), newName("Too much"), "ADMIN_ACCOUNTS").refused(400);
    newRole(shop.owner(), newName("Too much"), "BOOK").refused(400);

    // The operations admin gives it like every other role of the shop
    String phone = newPhone();
    shop.operations().api().post("/auth/admin/create-staff", "fullName", "Two in one", "phone", phone, "password", PASSWORD, "roles", List.of(key)).ok();
    var person = signedIn(phone, PASSWORD);
    person.get("/shop/my-work").ok();
    person.get("/shop/washing").ok();
    person.get("/shop/board").refused(403);
    assertThat(person.get("/users/me").ok().text("$.role")).isEqualTo("staff");
    assertThat(person.get("/users/me").ok().text("$.roles[0].name")).isEqualTo(name);

    // One tick less, and it is gone with the next tap. One more, and it is there
    change(shop.owner(), key, List.of("IRON", "PACK")).ok();
    person.get("/shop/washing").refused(403);
    person.get("/shop/checks").ok();

    // Nobody loses the work without a word: first another role, then it is switched off
    UUID id = idOf(shop.owner().api().get("/admin/roles"), key);
    shop.owner().api().put("/admin/roles/" + id, "name", name, "work", List.of("IRON"), "active", false, "reason", "Test").refused(400);
    var history = db.queryForList("select what, reason from change_log where subject = 'role' and subject_id = ? order by id", id.toString());
    assertThat(history).extracting(entry -> entry.get("what")).containsExactly("created", "work");
    assertThat(shop.owner().api().get("/admin/history?from=" + Shop.day(0) + "&to=" + Shop.day(0) + "&subject=role").ok().text()).contains(name);
    assertThat(shop.accounts().api().get("/admin/history?from=" + Shop.day(0) + "&to=" + Shop.day(0) + "&subject=role").ok().text()).doesNotContain(name);
  }

  @Test
  void aStandardRoleCanBeChangedAndPutBack() {
    var owner = shop().owner();
    var packer = staff(UserRole.packer);
    packer.api().get("/shop/washing").refused(403);
    change(shop().operations(), "packer", List.of("PACK", "WASH")).refused(403);
    change(owner, "packer", List.of("PACK", "WASH")).ok();
    packer.api().get("/shop/washing").ok();
    packer.api().get("/shop/ironing").refused(403); // this tick is taken away
    change(owner, "packer", null).ok();
    packer.api().get("/shop/washing").refused(403);
    packer.api().get("/shop/ironing").ok();
  }

  @Test
  void workOfTheOfficeComesOnlyFromTheOwnerAndNeedsThePassword() {
    var shop = shop();
    String name = newName("Phone desk");
    shop.owner().api().post("/admin/roles", "name", name, "work", List.of("BOOK_FOR_CALLER"), "active", true).refused(400);
    String key = keyOf(newRole(shop.owner(), name, "BOOK_FOR_CALLER"), name);
    var person = staff(UserRole.packer);
    give(shop.operations(), person, List.of(), key).refused(403);
    give(shop.operations(), person, List.of("REFUNDS"), "packer").refused(403);
    shop.owner().api().put("/auth/admin/staff/" + person.id(), "fullName", person.name(), "phone", person.phone(), "roles", List.of(key), "active", true, "reason", "Test").refused(400);
    give(shop.owner(), person, List.of(), "packer", key).ok();

    person.api().get("/admin/customers").ok();
    person.api().get("/orders/search").ok();
    person.api().get("/shop/checks").ok();
    person.api().get("/admin/cash").refused(403);
    person.api().get("/admin/stops").refused(403);
    // Now it is the account of somebody in the office
    shop.operations().api().put("/auth/admin/staff/" + person.id() + "/deactivate", "reason", "Test").refused(403);
    assertThat(shop.operations().api().get("/admin/staff").ok().text()).doesNotContain(person.id().toString());

    // A role of the shop that gets work of the office takes the people along
    var packer = staff(UserRole.packer);
    change(shop.owner(), "packer", List.of("PACK", "CASH")).ok();
    packer.api().get("/admin/cash").ok();
    shop.operations().api().put("/auth/admin/staff/" + packer.id() + "/deactivate", "reason", "Test").refused(403);
  }

  @Test
  void onePersonGetsOneMoreKindOfWorkBesideTheRole() {
    var shop = shop();
    var delivery = staff(UserRole.delivery_man);
    give(shop.owner(), delivery, List.of("COUPONS"), "delivery_man").ok();
    delivery.api().get("/admin/coupons").ok();
    staff(UserRole.delivery_man).api().get("/admin/coupons").refused(403);
    assertThat(shop.owner().api().get("/admin/staff").ok().<List<List<String>>>read("$[?(@.id == '" + delivery.id() + "')].extraRights").get(0)).containsExactly("COUPONS");
    give(shop.owner(), delivery, List.of("ADMIN_ACCOUNTS"), "delivery_man").refused(400);
    give(shop.owner(), delivery, List.of()).refused(400); // nothing at all is no work
    give(shop.owner(), delivery, List.of("DELIVER")).ok(); // but a single work without a role is
    delivery.api().get("/delivery/stops").ok();
    delivery.api().get("/admin/coupons").refused(403);
  }

  @Test
  void nobodyChangesTheOwnWorkButTheOwnerSaysWhatTheOwnerReallyDoes() {
    var shop = shop();
    var owner = staff(UserRole.owner);
    assertThat(shop.operations().api().get("/admin/stops").ok().text()).doesNotContain(owner.id().toString());
    give(owner, owner, List.of(), "owner", "delivery_man", "ironer").ok();
    assertThat(shop.operations().api().get("/admin/stops").ok().text()).contains(owner.id().toString());
    assertThat(rights(owner)).contains("ADMIN_ACCOUNTS", "DELIVER", "SHOP_NUMBERS").doesNotContain("BOOK");
    UUID order = shop.book(customer(), shop.item(1, "Shirt", "Iron"));
    shop.give(shop.pickup(order), owner).ok();
    give(owner, owner, List.of(), "ironer").refused(400);

    // Somebody who may make accounts does not get more by it
    var helper = staff(UserRole.packer);
    give(shop.owner(), helper, List.of("STAFF_ACCOUNTS"), "packer").ok();
    give(helper, helper, List.of("STAFF_ACCOUNTS", "CASH"), "packer").refused(403);
    helper.api().post("/admin/roles", "name", newName("Mine"), "work", List.of("CASH"), "active", true, "ownPassword", PASSWORD).refused(403);
  }

  /** In a small shop nobody may have this work. Then the owner hears it. */
  @Test
  void withoutAShiftLeadTheOwnerGetsTheMessagesOfTheShop() {
    var shop = shop();
    var owner = shop.owner();
    String title = "For the same day: ";
    List<UUID> leads = db.queryForList("update users set is_active = false where role in ('shift_lead', 'stain_expert') and is_active and id <> ? returning id", UUID.class, shop.shiftLead().id());
    UUID first = sameDay(shop);
    assertThat(shop.shiftLead().api().get("/notifications").ok().text()).contains(title + number(first));
    assertThat(owner.api().get("/notifications").ok().text()).doesNotContain(title + number(first));

    db.update("update users set is_active = false where id = ?", shop.shiftLead().id());
    try {
      UUID second = sameDay(shop);
      assertThat(owner.api().get("/notifications").ok().text()).contains(title + number(second));
      var packer = staff(UserRole.packer);
      give(owner, packer, List.of("LEAD_SHOP"), "packer").ok();
      UUID third = sameDay(shop);
      assertThat(packer.api().get("/notifications").ok().text()).contains(title + number(third));
      assertThat(owner.api().get("/notifications").ok().text()).doesNotContain(title + number(third));
      db.update("update users set is_active = false where id = ?", packer.id());
    } finally {
      db.update("update users set is_active = true where id = ?", shop.shiftLead().id());
      leads.forEach(id -> db.update("update users set is_active = true where id = ?", id));
    }
  }

  private UUID sameDay(Shop shop) {
    var customer = customer();
    String day = Shop.day(3 + NAMES.incrementAndGet() % 5);
    return shop.tryToBook(customer, null, new Shop.Visits(shop.address(customer), day, 1, day, 4), shop.item(1, "Shirt", "Iron")).ok().id();
  }

  private String number(UUID order) {
    return db.queryForObject("select order_number from orders where id = ?", String.class, order);
  }

  /** One man alone in the morning: he brings the bag, takes it in, irons it, and counts the cash. The owner hears about the cash. */
  @Test
  void onePersonCanDoAllStepsOfAnOrder() {
    var shop = shop();
    var one = staff(UserRole.delivery_man);
    give(shop.owner(), one, List.of("CASH"), "delivery_man", "shift_lead", "ironer", "packer").ok();
    var customer = customer();
    UUID order = shop.book(customer, shop.item(1, "Shirt", "Iron"));
    shop.give(shop.pickup(order), one).ok();
    one.api().post("/delivery/stops/" + shop.pickup(order) + "/count", shop.count(order, shop.seenByOffice(order).money("$.totalAmount"), 1)).ok();
    one.api().post("/shop/bags/" + shop.seenByOffice(order).text("$.bagNumber") + "/receive").ok();
    assertThat(shop.seenByOffice(order).text("$.status")).isEqualTo("in_shop");

    one.api().post("/admin/cash/transfers", "from", "owner", "to", "shop_cash", "amount", 300, "reason", "Change for the day").ok();
    one.api().post("/admin/cash/change", "personId", one.id(), "amount", 300).ok();
    one.api().post("/delivery/cash/envelopes", "expected", 300, "amount", 300, "handedTo", "box", "waiting", 0).ok();
    UUID envelope = db.queryForObject("select id from cash_envelopes where delivery_man_id = ?", UUID.class, one.id());
    one.api().put("/admin/cash/envelopes/" + envelope + "/count", "amount", 300).ok();
    assertThat(shop.owner().api().get("/notifications").ok().text()).contains("Own envelope counted: " + one.name());
  }

  /** Two hats, one head: a booking tells the office and the shift lead, and neither message stands in the way of the other. */
  @Test
  void whoWorksInTheOfficeAndInTheShopHearsBoth() {
    var shop = shop();
    var both = staff(UserRole.packer);
    give(shop.owner(), both, List.of(), "operations_admin", "shift_lead", "stain_expert").ok();
    UUID order = sameDay(shop);
    var messages = both.api().get("/notifications").ok();
    assertThat(messages.text()).contains("New order " + number(order), "For the same day: " + number(order));

    // The same words come only once, although it is news for the office and for the shop
    UUID inWork = shop.inTheShop(customer(), shop.item(1, "Shirt", "Iron"));
    shop.open(inWork, 1).ok();
    String piece = db.queryForObject("select id::text from pieces where order_id = ?", String.class, inWork);
    shop.shiftLead().api().post("/shop/parts/" + db.queryForObject("select id::text from order_parts where order_id = ?", String.class, inWork) + "/next",
        "from", "sorted", "ironerId", shop.ironer().id()).ok();
    shop.ironer().api().post("/shop/pieces/" + piece + "/condition", "marks", List.of("tear"), "note", "Seen late").ok();
    assertThat(both.api().get("/notifications").ok().<List<String>>read("$[?(@.title == 'Found on a piece: " + number(inWork) + "')].title")).hasSize(1);
    db.update("update users set is_active = false where id = ?", both.id());
  }

  @Test
  void aMessageGoesToEverybodyWithTheRole() {
    var shop = shop();
    String name = newName("Night watch");
    String key = keyOf(newRole(shop.owner(), name, "SEE_PLACES"), name);
    var person = staff(UserRole.ironer);
    give(shop.operations(), person, List.of(), "ironer", key).ok();
    assertThat(shop.accounts().api().get("/admin/notifications/roles").ok().text()).contains(name);
    var sent = shop.owner().api().post("/admin/notifications/broadcast", "title", "Lock the door", "body", "Please lock it at ten.", "role", key).ok();
    assertThat(sent.text("$.message")).isEqualTo("Sent to 1 recipient(s)");
    assertThat(person.api().get("/notifications").ok().text()).contains("Lock the door");
  }
}
