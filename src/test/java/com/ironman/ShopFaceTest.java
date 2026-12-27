package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ironman.service.Bangla;
import com.ironman.support.Api;
import com.ironman.support.Shop;
import com.ironman.support.Shop.Visits;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;

/** What the owner changes without a programmer: services, times, rules, lists, the name, the texts, the policies and the messages. */
@Isolated // it counts for everybody, and goes back at the end
class ShopFaceTest extends ApiTest {
  @Autowired
  private Bangla bangla;

  @AfterEach
  void asTheSystemBringsIt() {
    db.update("update shop_identity set name = null, name_bn = null, tagline = null, tagline_bn = null, address = null, address_bn = null, city = null, city_bn = null, "
        + "main_color = null, accent_color = null, logo_id = null");
    UUID owner = shop().owner().id();
    db.update("insert into shop_texts (key, changed_by, reason) select distinct key, ?::uuid, 'As before' from shop_texts", owner);
  }

  private static Map<String, Object> service(Object... other) {
    var all = new HashMap<>(Api.fields("name", "Carpet wash", "nameBn", "কার্পেট ধোয়া", "description", "Carpets up to 2 metres", "icon", "home", "part", "laundry",
        "needsCleaning", true, "needsIroning", false, "days", 4, "sameDayHours", 0, "offered", true, "displayOrder", 20, "reason", "Customers ask for it"));
    all.putAll(Api.fields(other));
    return all;
  }

  private static UUID idOf(Api.Answer services, String name) {
    return UUID.fromString(services.ok().<List<String>>read("$[?(@.name == '" + name + "')].id").get(0));
  }

  @Test
  void aNewServiceCanBeBookedAndGoesThroughTheShop() {
    var shop = shop();
    var rashed = shop.accounts().api();
    var tanvir = customer();
    String name = "Carpet wash " + UUID.randomUUID().toString().substring(0, 6);
    var wanted = service("name", name, "nameBn", "কার্পেট " + name.substring(12));
    UUID id = idOf(rashed.post("/admin/pricing/services", wanted), name);
    rashed.post("/admin/pricing/services", wanted).refused(400); // the same name
    rashed.post("/admin/pricing/services", service("name", "Nothing", "nameBn", "কিছু না", "needsCleaning", false)).refused(400);
    rashed.post("/admin/pricing/services", service("name", "Later", "nameBn", "পরে", "days", null)).refused(400);
    rashed.post("/admin/pricing/services", service("name", "Odd", "nameBn", "অন্য", "icon", "javascript:x")).refused(400);
    shop.operations().api().post("/admin/pricing/services", service("name", "Other")).refused(403);
    assertThat(visitor().get("/services/categories").ok().<List<String>>read("$[?(@.id == '" + id + "')].icon")).containsExactly("home");

    var visits = new Visits(shop.address(tanvir), Shop.day(20), 1, Shop.day(25), 2);
    assertThat(shop.tryToBook(tanvir, null, visits, shop.item(1, "Shirt", name)).refused(400).text("$.detail")).contains("not offered");
    rashed.post("/admin/pricing", Api.fields("clothingTypeId", shop.clothing("Shirt"), "serviceCategoryId", id, "price", 200, "reason", "First price")).ok();
    var early = new Visits(visits.address(), Shop.day(20), 1, Shop.day(21), 2);
    assertThat(shop.tryToBook(tanvir, null, early, shop.item(1, "Shirt", name)).refused(400).text("$.detail")).contains("needs 4 days");
    shop.tryToBook(tanvir, null, visits, shop.item(1, "Shirt", name)).ok();
    assertThat(bangla.in("bn", name)).isEqualTo("কার্পেট " + name.substring(12));

    // It has no ironing, so after the washing it is ready to be packed
    UUID order = shop.inTheShop(tanvir, shop.item(1, "Shirt", name));
    shop.open(order, 1).ok();
    shop.pack(order);
    assertThat(shop.seenByOffice(order).text("$.status")).isIn("ready", "delivery_planned");

    // What happens with it in the shop stays, whatever the page sends
    var changed = rashed.put("/admin/pricing/services/" + id, service("name", name + " big", "nameBn", "বড় " + name.substring(12), "part", "dry_cleaning", "needsIroning", true, "offered", false)).ok();
    var row = changed.<List<Map<String, Object>>>read("$[?(@.id == '" + id + "')]").get(0);
    assertThat(row).containsEntry("name", name + " big").containsEntry("part", "laundry").containsEntry("needsIroning", false).containsEntry("offered", false);
    assertThat(visitor().get("/services/categories").ok().text()).doesNotContain(id.toString());
    assertThat(rashed.get("/admin/history?from=" + Shop.day(0) + "&to=" + Shop.day(0) + "&subject=service&q=Carpet").ok().<List<String>>read("$.entries[*].what"))
        .contains("name", "offered");
    assertThatThrownBy(() -> db.update("update service_categories set needs_ironing = true where id = ?", id)).isInstanceOf(DataAccessException.class);
  }

  @Test
  void otherHoursAreANewTimeAndWhatIsBookedKeepsTheOldOne() {
    var shop = shop();
    var farzana = shop.operations().api();
    var kamal = customer();
    farzana.post("/admin/windows", "startsAt", "22:00", "endsAt", "22:15", "visits", 5, "offered", true, "reason", "Too short").refused(400);
    farzana.post("/admin/windows", "startsAt", "23:45", "endsAt", "00:30", "visits", 5, "offered", true, "reason", "Over midnight").refused(400);
    farzana.post("/admin/windows", "visits", 5, "offered", true, "reason", "No hours").refused(400);
    var added = farzana.post("/admin/windows", "startsAt", "22:00", "endsAt", "23:00", "visits", 5, "offered", true, "reason", "Late customers").ok();
    int late = added.<List<Integer>>read("$.windows[?(@.startsAt == '22:00' || @.startsAt == '22:00:00')].id").get(0);
    try {
      assertThat(farzana.post("/admin/windows", "startsAt", "22:30", "endsAt", "23:30", "visits", 5, "offered", true, "reason", "Over another").refused(400).text("$.detail"))
          .contains("22:00 to 23:00");
      String booked = shop.tryToBook(kamal, null, new Visits(shop.address(kamal), Shop.day(20), late, Shop.day(22), 2), shop.item(1, "Shirt", "Iron")).ok().text("$.id");
      farzana.put("/admin/windows/" + late, "startsAt", "22:15", "endsAt", "23:15", "visits", 7, "offered", true, "reason", "A bit later").ok();
      assertThat(visitor().get("/services/slots?days=1&from=" + Shop.day(20)).ok().text()).contains("22:15").doesNotContain("\"startsAt\":\"22:00");
      assertThat(kamal.api().get("/orders/" + booked).ok().text()).contains("22:00");
      // Back to the first hours: the old row is used again, no third one
      int now = db.queryForObject("select id from time_windows where starts_at = '22:15' and is_active", Integer.class);
      farzana.put("/admin/windows/" + now, "startsAt", "22:00", "endsAt", "23:00", "visits", 5, "offered", true, "reason", "As before").ok();
      assertThat(db.queryForObject("select id from time_windows where starts_at = '22:00' and is_active", Integer.class)).isEqualTo(late);
    } finally {
      db.update("update time_windows set is_active = false where starts_at >= '22:00'");
    }
  }

  @Test
  void theHoursOfTheRulesAreTheOwnersAndAnOrderKeepsItsOwn() {
    var shop = shop();
    var hasan = shop.owner().api();
    var imran = customer();
    UUID old = shop.inTheShop(imran, shop.item(1, "Shirt", "Iron"));
    var before = hasan.get("/admin/numbers").ok();
    assertThat(before.<Integer>read("$.searchHours")).isEqualTo(48);
    assertThat(shop.accounts().api().put("/admin/numbers", numbers(before, Map.of("answerHours", 24))).refused(400).text("$.detail")).contains("Only the owner");
    hasan.put("/admin/numbers", numbers(before, Map.of("doorWaitMinutes", 0))).refused(400);
    // A page from before this change does not send them, and nothing changes
    var without = numbers(before, Map.of("deliveryCharge", 41));
    List.of("claimHours", "answerHours", "searchHours", "doorWaitMinutes", "refundDays").forEach(without::remove);
    assertThat(hasan.put("/admin/numbers", without).ok().<Integer>read("$.refundDays")).isEqualTo(5);
    try {
      hasan.put("/admin/numbers", numbers(before, Map.of("claimHours", 72, "answerHours", 24, "searchHours", 12, "doorWaitMinutes", 1, "refundDays", 1))).ok();
      assertThat(visitor().get("/services/numbers").ok().text()).contains("\"answerHours\":24", "\"doorWaitMinutes\":1", "\"refundDays\":1");
      UUID next = shop.inTheShop(imran, shop.item(1, "Shirt", "Iron"));
      missing(shop, old);
      missing(shop, next);
      // 13 hours: only the order with the new rule has waited long enough
      assertThat(db.queryForObject("select count(*) from pieces p join orders o on o.id = p.order_id join shop_settings s on s.version = o.settings_version "
          + "where o.id = any(array[?, ?]::uuid[]) and p.missing_since + make_interval(hours => s.search_hours) <= now()", Integer.class, old, next)).isEqualTo(1);

      var visits = new Visits(shop.address(imran), Shop.day(20), 1, Shop.day(21), 2);
      UUID paid = shop.tryToBook(imran, null, visits, shop.item(1, "Shirt", "Iron")).ok().id();
      imran.api().post("/orders/" + paid + "/payments/bkash", "transactionId", "FACE7" + UUID.randomUUID().toString().substring(0, 5).toUpperCase()).status();
      imran.api().put("/orders/" + paid + "/cancel").ok();
      assertThat(imran.api().get("/notifications").ok().text()).doesNotContain("5 working days");
    } finally {
      hasan.put("/admin/numbers", numbers(before, Map.of())).ok();
    }
    assertThat(bangla.in("bn", "Your BDT 140 come back within 1 working day.")).isEqualTo("আপনার 140 টাকা 1 কর্মদিবসের মধ্যে ফেরত দেওয়া হবে।");
    assertThat(bangla.in("bn", "You get our answer in writing within 24 hours.")).isEqualTo("24 ঘণ্টার মধ্যে আমাদের লিখিত উত্তর পাবেন।");
  }

  private void missing(Shop shop, UUID order) {
    shop.open(order, 1).ok();
    String piece = db.queryForObject("select id::text from pieces where order_id = ? limit 1", String.class, order);
    shop.packer().api().post("/shop/pieces/" + piece + "/missing").ok();
    db.update("update pieces set missing_since = now() - interval '13 hours' where id = ?::uuid", piece);
  }

  @Test
  void theListsGrowAndNothingOldLosesItsWord() {
    var shop = shop();
    var hasan = shop.owner().api();
    var rashed = shop.accounts().api();
    String tail = UUID.randomUUID().toString().substring(0, 6);
    var rent = Api.fields("name", "Rent " + tail, "nameBn", "ভাড়া " + tail, "offered", true, "displayOrder", 50, "reason", "Every month");
    rashed.post("/admin/shop/lists/expense", rent).refused(403);
    hasan.post("/admin/shop/lists/expense", rent).ok();
    hasan.post("/admin/shop/lists/expense", rent).refused(400);
    hasan.post("/admin/shop/lists/anything", rent).refused(404);
    String code = "rent_" + tail;
    assertThat(rashed.get("/admin/expenses/kinds").ok().<List<String>>read("$[*].code")).contains(code, "other").doesNotContain("wage", "shortage");
    var expense = Api.fields("kind", code, "description", "January", "amount", 100, "paidFrom", "owner", "takenByName", "Landlord");
    var paid = rashed.post("/admin/expenses", expense).ok();
    assertThat(paid.text("$.kindName") + "|" + paid.text("$.kindNameBn")).isEqualTo("Rent " + tail + "|ভাড়া " + tail);
    expense.put("kind", "nonsense");
    rashed.post("/admin/expenses", expense).refused(400);

    rent.put("offered", false);
    hasan.put("/admin/shop/lists/expense/" + code, rent).ok();
    expense.put("kind", code);
    rashed.post("/admin/expenses", expense).refused(400);
    assertThat(rashed.get("/admin/expenses").ok().<List<String>>read("$[*].kindName")).contains("Rent " + tail);
    rent.put("name", "Other " + tail);
    rent.put("nameBn", "অন্য " + tail);
    assertThat(hasan.put("/admin/shop/lists/expense/other", rent).refused(400).text("$.detail")).contains("cannot be switched off");

    var worn = Api.fields("name", "Worn collar " + tail, "nameBn", "ক্ষয়ে যাওয়া কলার " + tail, "offered", true, "displayOrder", 50, "reason", "Seen often");
    hasan.post("/admin/shop/lists/mark", worn).ok();
    UUID order = shop.inTheShop(customer(), shop.item(1, "Shirt", "Iron"));
    shop.open(order, 1).ok();
    String shirt = db.queryForObject("select id::text from pieces where order_id = ?", String.class, order);
    shop.stainExpert().api().post("/shop/pieces/" + shirt + "/condition", "marks", List.of("worn_collar_" + tail)).ok();
    shop.stainExpert().api().post("/shop/pieces/" + shirt + "/condition", "marks", List.of("nonsense")).refused(400);
    assertThat(visitor().get("/services/shop").ok().<List<String>>read("$.marks[*].nameBn")).contains("ক্ষয়ে যাওয়া কলার " + tail);
    assertThatThrownBy(() -> db.update("insert into piece_conditions (piece_id, marks, recorded_by) values (?::uuid, array['nonsense'], ?)", shirt, shop.packer().id()))
        .isInstanceOf(DataAccessException.class).hasMessageContaining("not in the list");
  }

  @Test
  void theNameTheColoursAndTheLogo() throws IOException {
    var shop = shop();
    var hasan = shop.owner().api();
    assertThat(visitor().get("/services/shop").ok().<String>read("$.name")).isNull();
    var logo = hasan.upload("/admin/shop/logo", clearPng(), Instant.now()).ok();
    assertThat(logo.<Boolean>read("$.clear")).isTrue();
    hasan.upload("/admin/shop/logo", "<svg onload=alert(1)>".getBytes(), Instant.now()).refused(400);
    var look = Api.fields("name", "Fresh & Co", "nameBn", "ফ্রেশ", "tagline", "Clean at last", "address", "Road 5", "city", "Chattogram", "mainColor", "#0B3D2E", "accentColor", "#B45309",
        "logoId", logo.text("$.id"), "reason", "New name");
    shop.operations().api().put("/admin/shop", look).refused(403);
    hasan.put("/admin/shop", look).ok();
    hasan.put("/admin/shop", look).refused(400); // nothing is different
    var seen = visitor().get("/services/shop").ok();
    assertThat(seen.text("$.name") + seen.text("$.mainColor") + seen.text("$.city")).isEqualTo("Fresh & Co#0b3d2eChattogram");
    var file = visitor().get("/services/shop/logos/" + logo.text("$.id")).ok();
    assertThat(file.headers().firstValue("Content-Type")).contains("image/png");
    assertThat(ImageIO.read(new ByteArrayInputStream(file.body())).getRGB(0, 0) >>> 24).isZero(); // one can still see through it

    look.put("accentColor", "#ffe066");
    assertThat(hasan.put("/admin/shop", look).refused(400).text("$.detail")).contains("cannot be read");
    look.put("accentColor", "red; background:url(x)");
    hasan.put("/admin/shop", look).refused(400);

    var newcomer = customer();
    assertThat(newcomer.api().get("/notifications").ok().text()).contains("Welcome to Fresh & Co");
    assertThat(inBangla(newcomer.id())).contains("ফ্রেশ-এ স্বাগতম");
    assertThat(hasan.get("/admin/history?from=" + Shop.day(0) + "&to=" + Shop.day(0) + "&subject=identity").ok().<List<String>>read("$.entries[*].what")).contains("name", "logo");
  }

  private static byte[] clearPng() throws IOException {
    var picture = new BufferedImage(200, 80, BufferedImage.TYPE_INT_ARGB);
    var canvas = picture.createGraphics();
    canvas.setColor(Color.BLUE);
    canvas.fillOval(50, 10, 60, 60);
    canvas.dispose();
    var file = new ByteArrayOutputStream();
    ImageIO.write(picture, "png", file);
    return file.toByteArray();
  }

  @Test
  void theTextsOfTheWebsiteAndThePolicies() {
    var shop = shop();
    var hasan = shop.owner().api();
    shop.accounts().api().put("/admin/shop/texts", "key", "site.steps.title", "english", "So it goes", "reason", "Shorter").refused(403);
    hasan.put("/admin/shop/texts", "key", "site.steps.title", "english", "So it goes", "bangla", "যেভাবে চলে", "reason", "Shorter").ok();
    hasan.put("/admin/shop/texts", "key", "site.steps.title", "english", "So it goes", "bangla", "যেভাবে চলে", "reason", "Again").refused(400);
    hasan.put("/admin/shop/texts", "key", "site.promises.1", "shown", false, "reason", "Not true yet").ok();
    hasan.put("/admin/shop/texts", "key", "secret.key", "english", "x", "reason", "Odd").refused(404);
    hasan.put("/admin/shop/texts", "key", "site.steps.title", "english", "x".repeat(601), "reason", "Too long").refused(400);
    var texts = visitor().get("/services/shop").ok().<Map<String, Map<String, Object>>>read("$.texts");
    assertThat(texts.get("steps.title")).containsEntry("english", "So it goes").containsEntry("bangla", "যেভাবে চলে").containsEntry("shown", true);
    assertThat(texts.get("promises.1")).containsEntry("shown", false);
    // Empty is the standard again, and every version stays
    var back = hasan.put("/admin/shop/texts", "key", "site.steps.title", "reason", "As before").ok();
    assertThat(visitor().get("/services/shop").ok().<Map<String, Object>>read("$.texts")).doesNotContainKey("steps.title");
    assertThat(back.<List<String>>read("$.before[?(@.key == 'site.steps.title')].english")).contains("So it goes");
    assertThatThrownBy(() -> db.update("delete from shop_texts")).isInstanceOf(DataAccessException.class);

    assertThat(visitor().get("/services/policies/refund").ok().<String>read("$.english")).isNull();
    hasan.put("/admin/shop/texts", "key", "policy.refund", "english", "## Money back\nWithin {refund time}.", "bangla", "## টাকা ফেরত\n{refund time}", "reason", "Our lawyer").ok();
    var policy = visitor().get("/services/policies/refund").ok();
    assertThat(policy.text("$.english")).startsWith("## Money back");
    assertThat(policy.text("$.since")).isEqualTo(Shop.day(0));
    visitor().get("/services/policies/anything").ok();
    assertThat(hasan.get("/admin/history?from=" + Shop.day(0) + "&to=" + Shop.day(0) + "&subject=text").ok().<List<String>>read("$.entries[*].about")).contains("policy.refund");
  }

  @Test
  void theOfficeWritesTheMessagesToCustomersInItsOwnWords() {
    var shop = shop();
    var hasan = shop.owner().api();
    var catalogue = hasan.get("/admin/shop/messages").ok();
    assertThat(catalogue.<List<String>>read("$.occasions[*].lines[*].standardBn")).hasSizeGreaterThan(100).doesNotContainNull();
    String key = "message.Your order {0}";
    assertThat(hasan.put("/admin/shop/messages", "key", key, "english", "Thanks!", "reason", "Kind").refused(400).text("$.detail")).contains("{ }");
    hasan.put("/admin/shop/messages", "key", key, "english", "Thanks for {1}", "reason", "Kind").refused(400);
    hasan.put("/admin/shop/messages", "key", key, "english", "Thanks {name} for {0}", "reason", "Kind").refused(400);
    hasan.put("/admin/shop/messages", "key", "message.Not paid: {0}", "english", "Hey {0}", "reason", "For staff").refused(404);
    hasan.put("/admin/shop/messages", "key", key, "english", "Thank you! We have order {0}", "bangla", "ধন্যবাদ! অর্ডার {0} পেয়েছি", "reason", "Kind").ok();
    hasan.put("/admin/shop/messages", "key", "message.{0} pieces, {1}.", "english", "For {1} we do {0} pieces.", "reason", "Other order").ok();

    var sadia = customer();
    UUID order = shop.book(sadia, shop.item(5, "Shirt", "Iron"));
    String number = shop.seenBy(sadia, order).text("$.orderNumber");
    String all = sadia.api().get("/notifications").ok().text();
    assertThat(all).contains("Thank you! We have order " + number, "For BDT 140 we do 5 pieces.");
    assertThat(inBangla(sadia.id())).contains("ধন্যবাদ! অর্ডার " + number + " পেয়েছি", "5টি কাপড়, 140 টাকা।");
    // The shop itself reads the words of the system
    assertThat(shop.operations().api().get("/notifications").ok().text()).contains("New order " + number).doesNotContain("Thank you! We have order " + number);

    hasan.put("/admin/shop/messages", "key", key, "reason", "As before").ok();
    UUID next = shop.book(sadia, shop.item(5, "Shirt", "Iron"));
    assertThat(sadia.api().get("/notifications").ok().text()).contains("Your order " + shop.seenBy(sadia, next).text("$.orderNumber"));
  }

  private String inBangla(UUID person) {
    return db.queryForObject("select string_agg(title_bn || ' ' || body_bn, ' ') from notifications where user_id = ?", String.class, person);
  }

  private static Map<String, Object> numbers(Api.Answer now, Map<String, Object> other) {
    Map<String, Object> all = new HashMap<>(now.<Map<String, Object>>read("$"));
    all.remove("changes");
    all.put("reason", "For a test");
    all.putAll(other);
    return all;
  }
}
