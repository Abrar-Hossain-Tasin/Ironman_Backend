package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ironman.service.LostPieces;
import com.ironman.support.Api;
import com.ironman.support.Person;
import com.ironman.support.Shop;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;

/** Something is damaged, lost or wrong: who may say it, until when, who decides, and what is paid. */
class ClaimTest extends ApiTest {
  @Autowired
  private LostPieces lostPieces;

  /** CU-15: after 47 hours it goes through. After 49 hours the customer reads the phone number of the shop. */
  @Test
  void aReportIsPossibleFor48Hours() {
    var shop = shop();
    var imran = customer();
    UUID order = shop.packed(imran, shop.item(1, "Shirt", "Iron"));
    imran.api().post("/orders/" + order + "/issues", "type", "damage", "description", "A hole", "itemId", item(shop, order, 0)).refused(400);
    shop.handOut(order, 60).ok();
    shop.handOver(order, 60, 60, null, null).ok();
    imran.api().post("/orders/" + order + "/issues", "type", "damage", "description", "A hole").refused(400); // which piece?

    broughtBefore(order, 49);
    var tooLate = imran.api().post("/orders/" + order + "/issues", "type", "damage", "description", "A hole", "itemId", item(shop, order, 0)).refused(400);
    assertThat(tooLate.text()).contains("48 hours", "+8801700000001");
    broughtBefore(order, 47);
    var report = imran.api().post("/orders/" + order + "/issues", "type", "damage", "description", "A hole", "itemId", item(shop, order, 0),
        "customerPrice", 1200, "ageMonths", 12).ok();
    assertThat(report.text("$.itemId")).isEqualTo(item(shop, order, 0)); // so the page knows that nothing is left to report about this line
    assertThat(report.money("$.limit")).isEqualByComparingTo("200"); // 10 times 20 taka
    imran.api().post("/orders/" + order + "/issues", "type", "damage", "description", "Again", "itemId", item(shop, order, 0)).refused(400);
    // Somebody calls later, and the office writes it down
    broughtBefore(order, 72);
    shop.operations().api().post("/orders/" + order + "/issues", "type", "late", "description", "It came a day late").ok();
    assertThat(imran.api().get("/orders/" + order + "/issues").ok().<List<String>>read("$[*].type")).containsExactlyInAnyOrder("damage", "late");
    customer().api().get("/orders/" + order + "/issues").refused(404);
    customer().api().post("/orders/" + order + "/issues", "type", "other", "description", "Not mine").refused(404);
  }

  /** AD-05 and OW-03: 4,000 taka at most for a suit, and its 400 taka for the work. The operations admin proposes, the owner decides. */
  @Test
  void aDamagedSuitIsPaidUpToTheLimit() throws IOException {
    var shop = shop();
    var imran = customer();
    UUID order = shop.packed(imran, shop.item(1, "Suit (coat and trousers)", "Dry Clean"), shop.item(1, "Shirt", "Iron"));
    var before = shop.seenByOffice(order);
    assertThat(before.money("$.totalAmount")).isEqualByComparingTo("420");
    shop.handOut(order, 420).ok();
    shop.handOver(order, 420, 420, null, null).ok();
    List<String> suit = before.read("$.items[?(@.clothingName == 'Suit (coat and trousers)')].id");
    var report = imran.api().post("/orders/" + order + "/issues", "type", "damage", "description", "A burn on the jacket", "itemId", suit.isEmpty() ? item(shop, order, 0) : suit.get(0)).ok();
    UUID claim = report.id();
    assertThat(report.money("$.limit")).isEqualByComparingTo("4000");
    assertThat(report.money("$.work")).isEqualByComparingTo("400");
    imran.api().put("/orders/issues/" + claim + "/worth", "customerPrice", 9000, "ageMonths", 24).ok();
    var withPhoto = imran.api().upload("/orders/issues/" + claim + "/photos", photo(), Instant.now()).ok();
    String photo = withPhoto.text("$.photos[0].id");
    imran.api().get("/photos/" + photo).ok();
    shop.operations().api().get("/photos/" + photo).ok();
    shop.shiftLead().api().get("/photos/" + photo).refused(404); // reports are for the office
    customer().api().get("/photos/" + photo).refused(404);
    customer().api().upload("/orders/issues/" + claim + "/photos", photo(), Instant.now()).refused(404);

    var office = shop.operations().api();
    assertThat(problems(shop, order)).contains("claim");
    office.put("/admin/issues/" + claim + "/decision", "solution", "money", "amount", 3000, "answer", "We pay").refused(403);
    office.put("/admin/issues/" + claim + "/proposal", "solution", "money", "amount", 4001, "answer", "We pay").refused(400);
    var proposed = office.put("/admin/issues/" + claim + "/proposal", "solution", "money", "amount", 3000, "answer", "We are sorry about the burn").ok();
    assertThat(proposed.text("$.office.proposedAnswer")).isEqualTo("We are sorry about the burn");
    assertThat(proposed.<List<String>>read("$.office.pieces[0].people[*].name")).contains(shop.packer().name());
    assertThat(imran.api().get("/orders/" + order + "/issues").ok().text()).doesNotContain("We are sorry about the burn", shop.packer().name());

    var owner = shop.owner().api();
    assertThat(kindOf(shop.owner(), "To decide: " + before.text("$.orderNumber"))).isEqualTo("decide");
    assertThat(owner.get("/admin/decisions").ok().<List<String>>read("$.claims[*].id")).contains(claim.toString());
    owner.put("/admin/issues/" + claim + "/decision", "solution", "money", "amount", 4001, "answer", "We pay").refused(400);
    owner.put("/admin/issues/" + claim + "/decision", "solution", "money", "amount", 3500, "answer", "We burned it, and we pay for it").ok();
    owner.put("/admin/issues/" + claim + "/decision", "solution", "nothing", "answer", "No").refused(400);

    var answer = imran.api().get("/orders/" + order + "/issues").ok();
    assertThat(answer.text("$[0].answer")).isEqualTo("We burned it, and we pay for it");
    assertThat(answer.money("$[0].amount")).isEqualByComparingTo("3500");
    // The work on the suit costs nothing now, and the shirt and the delivery stay
    assertThat(shop.seenByOffice(order).money("$.money.due")).isEqualByComparingTo("-400");
    // The receipt adds up: the full price, and in a line of its own what the shop does not charge
    var lines = shop.seenBy(imran, order);
    assertThat(lines.<List<Integer>>read("$.items[?(@.clothingTypeName == 'Suit (coat and trousers)')].lessPieces")).containsExactly(1);
    assertThat(lines.<List<String>>read("$.items[?(@.clothingTypeName == 'Suit (coat and trousers)')].lessReason")).containsExactly("The shop pays for this piece, so the work costs nothing");
    assertThat(lines.<List<Integer>>read("$.items[?(@.clothingTypeName == 'Shirt')].lessPieces")).containsExactly(0);
    String receipt = new PdfTextExtractor(new PdfReader(imran.api().get("/orders/" + order + "/receipt").ok().body())).getTextFromPage(1);
    assertThat(receipt).contains("1 of them", "-400.00");
    // The words lie behind the drawn letters, or a Bangla receipt is only signs when somebody copies it
    assertThat(new String(new PdfReader(imran.api().get("/orders/" + order + "/receipt").ok().body()).getPageContent(1), java.nio.charset.StandardCharsets.ISO_8859_1)).contains("/ActualText");
    assertThat(problems(shop, order)).contains("compensation_to_pay", "money_to_give_back").doesNotContain("claim");
    assertThat(kindOf(shop.accounts(), "To pay: " + before.text("$.orderNumber"))).isEqualTo("give_back");

    var accounts = shop.accounts().api();
    List<Number> toPay = accounts.get("/admin/refunds").ok().read("$.toPay[?(@.issueId == '" + claim + "')].amount");
    assertThat(toPay.get(0).intValue()).isEqualTo(3500);
    // Beside it the price of the work goes back, and it says why
    List<String> claims = accounts.get("/admin/refunds").ok().read("$.toGiveBack[?(@.orderId == '" + order + "')].claim");
    assertThat(claims).hasSize(1);
    assertThat(claims.get(0)).startsWith("Suit (coat and trousers)");
    pay(accounts, claim, 3501).refused(400);
    assertThatThrownBy(() -> db.update("insert into refunds (order_id, kind, issue_id, amount, reason, method, requested_by, status, processed_by, processed_at, business_day, transaction_reference) "
        + "values (?, 'compensation', ?, 3501, 'Too much', 'bkash', ?, 'processed', ?, now(), shop_day(now()), 'TOOMUCH1')", order, claim, shop.accounts().id(), shop.accounts().id()))
        .isInstanceOf(DataAccessException.class).hasMessageContaining("Decided 3500.00");
  }

  /** T22: the office asks, the customer answers below the report. One question at a time, and only the office sees who has asked. */
  @Test
  void theOfficeAsksTheCustomerAboutAReport() {
    var shop = shop();
    var imran = customer();
    UUID order = shop.packed(imran, shop.item(1, "Shirt", "Iron"));
    shop.handOut(order, 60).ok();
    shop.handOver(order, 60, 60, null, null).ok();
    UUID claim = imran.api().post("/orders/" + order + "/issues", "type", "damage", "description", "A hole", "itemId", item(shop, order, 0)).ok().id();
    var office = shop.operations().api();
    imran.api().post("/admin/issues/" + claim + "/question", "text", "May I ask myself?").refused(403);
    imran.api().put("/orders/issues/" + claim + "/answer", "text", "Nobody has asked").refused(400);

    var asked = office.post("/admin/issues/" + claim + "/question", "text", "What did the shirt cost?").ok();
    assertThat(asked.text("$.questions[0].askedBy")).isEqualTo(shop.operations().name());
    office.post("/admin/issues/" + claim + "/question", "text", "And how old is it?").refused(400); // the first one is open
    assertThat(imran.api().get("/notifications").ok().text()).contains("A question about your report", "What did the shirt cost?");
    var seen = imran.api().get("/orders/" + order + "/issues").ok();
    assertThat(seen.text("$[0].questions[0].question")).isEqualTo("What did the shirt cost?");
    assertThat(seen.text("$[0].questions[0].askedBy")).isNull();

    customer().api().put("/orders/issues/" + claim + "/answer", "text", "1500").refused(404); // somebody else's report
    imran.api().put("/orders/issues/" + claim + "/answer", "text", " ").refused(400);
    imran.api().put("/orders/issues/" + claim + "/answer", "text", "1500").ok();
    imran.api().put("/orders/issues/" + claim + "/answer", "text", "1600").refused(400);
    assertThat(office.get("/admin/issues").ok().<List<String>>read("$[?(@.id=='" + claim + "')].questions[*].answer")).containsExactly("1500");
    assertThat(office.get("/notifications").ok().text()).contains("The customer has answered");
    office.post("/admin/issues/" + claim + "/question", "text", "And how old is it?").ok();

    shop.owner().api().put("/admin/issues/" + claim + "/decision", "solution", "nothing", "answer", "The hole was there before").ok();
    imran.api().put("/orders/issues/" + claim + "/answer", "text", "Two years").refused(400);
    office.post("/admin/issues/" + claim + "/question", "text", "One more thing?").refused(400);
  }

  /** A piece that nobody finds for 48 hours counts as lost. The shop pays, and does not wait for a report. */
  @Test
  void aMissingPieceCountsAsLostAfter48Hours() {
    var shop = shop();
    var imran = customer();
    UUID order = shop.inTheShop(imran, shop.item(1, "Suit (coat and trousers)", "Dry Clean"), shop.item(2, "Shirt", "Iron"));
    shop.open(order, 1, 2).ok();
    String suit = piece(shop, order, "Suit (coat and trousers)");
    shop.packer().api().post("/shop/pieces/" + suit + "/missing").ok();
    lostPieces.isLost(UUID.fromString(suit));
    assertThat(mark(suit)).isEqualTo("missing"); // only since a moment
    missingFor(suit, 49);
    lostPieces.isLost(UUID.fromString(suit));
    lostPieces.isLost(UUID.fromString(suit)); // twice changes nothing
    assertThat(mark(suit)).isEqualTo("lost");
    assertThat(shop.seenBy(imran, order).money("$.totalAmount")).isEqualByComparingTo("40"); // two shirts. The delivery was free, and it stays free
    var claims = imran.api().get("/orders/" + order + "/issues").ok();
    assertThat(claims.<List<String>>read("$[*].type")).containsExactly("missing");
    assertThat(claims.text("$[0].reportedBy")).isNull();
    assertThat(claims.money("$[0].limit")).isEqualByComparingTo("4000");
    UUID claim = UUID.fromString(claims.text("$[0].id"));
    imran.api().put("/orders/issues/" + claim + "/worth", "customerPrice", 6000, "ageMonths", 10).ok();

    // The shirts go on without it, and the order can end
    shop.pack(order);
    shop.owner().api().put("/admin/issues/" + claim + "/decision", "solution", "money", "amount", 4000, "answer", "We have lost it").ok();
    // Then somebody finds it behind the machine. Nothing was paid yet
    assertThat(shop.packer().api().get("/shop/missing-pieces").ok().<List<String>>read("$[*].piece.id")).contains(suit);
    // The packer looks where it was last, and asks who had it
    var sought = shop.packer().api().get("/shop/missing-pieces").ok();
    assertThat(sought.<List<String>>read("$[?(@.piece.id=='" + suit + "')].lastPlace").get(0)).isNotBlank();
    shop.packer().api().post("/shop/pieces/" + suit + "/found").ok();
    assertThat(mark(suit)).isEqualTo("refused");
    assertThat(shop.packer().api().get("/shop/missing-pieces").ok().<List<String>>read("$[*].piece.id")).doesNotContain(suit);
    assertThat(imran.api().get("/orders/" + order + "/issues").ok().text("$[0].withdrawn")).contains("found it");
    assertThat(shop.seenBy(imran, order).money("$.totalAmount")).isEqualByComparingTo("40");
    // The history keeps it, but a stranger with the number of the order does not read it
    assertThat(imran.api().get("/orders/" + order + "/tracking").ok().<List<String>>read("$[*].status")).containsSubsequence("missing", "found");
    assertThat(visitor().get("/tracking/" + shop.seenByOffice(order).text("$.orderNumber") + "?phone=" + imran.phone().substring(imran.phone().length() - 4)).ok().<List<String>>read("$[*].status")).isNotEmpty().doesNotContain("missing", "found");
    shop.accounts().api().post("/admin/issues/" + claim + "/payments", "amount", 100, "method", "cash", "signedBy", "Imran", "reason", "Suit (coat and trousers)").refused(400);
    shop.ready(shop.part(order, "dry_cleaning")).ok();
    assertThat(shop.seenByOffice(order).text("$.status")).isIn("ready", "delivery_planned");
  }

  /** Nothing is left to bring back, so the visit is off the list, and the order does not hang for ever. */
  @Test
  void anOrderOfWhichEverythingIsLostEnds() {
    var shop = shop();
    var rafi = customer();
    UUID order = shop.inTheShop(rafi, shop.item(2, "Shirt", "Iron"));
    shop.open(order, 2).ok();
    List<String> shirts = shop.seenOnBoard(order).read("$.parts[*].lines[*].pieces[*].id");
    for (String shirt : shirts) {
      shop.packer().api().post("/shop/pieces/" + shirt + "/missing").ok();
      missingFor(shirt, 50);
    }
    lostPieces.isLost(UUID.fromString(shirts.get(0)));
    assertThat(shop.seenByOffice(order).text("$.status")).isEqualTo("sorted"); // the other one can still turn up
    lostPieces.isLost(UUID.fromString(shirts.get(1)));
    var over = shop.seenByOffice(order);
    assertThat(over.text("$.status")).isEqualTo("delivered");
    assertThat(over.text("$.delivery.state")).isEqualTo("cancelled");
    assertThat(over.money("$.totalAmount")).isEqualByComparingTo("0");
    assertThat(rafi.api().get("/orders/" + order + "/issues").ok().<List<String>>read("$[*].id")).hasSize(2);

    // One of them turns up after all, and comes back free of charge
    shop.packer().api().post("/shop/pieces/" + shirts.get(0) + "/found").ok();
    shop.packer().api().post("/shop/pieces/" + shirts.get(0) + "/accept").ok();
    var again = shop.seenBy(rafi, order);
    assertThat(again.text("$.status")).isEqualTo("ready");
    assertThat(again.<Boolean>read("$.restNeedsTime")).isTrue();
    rafi.api().patch("/orders/" + order + "/reschedule", "delivery", Api.fields("day", Shop.day(9), "windowId", 2)).ok();
    assertThat(shop.seenBy(rafi, order).money("$.totalAmount")).isEqualByComparingTo("0");
  }

  /** A wrong piece is exchanged for free, and the price of its work comes off the next order. */
  @Test
  void aWrongPieceIsExchangedAndItsWorkBecomesACredit() {
    var shop = shop();
    var nusrat = customer();
    UUID order = shop.deliveredOrder(nusrat);
    UUID claim = nusrat.api().post("/orders/" + order + "/issues", "type", "wrong_item", "description", "This is not my shirt", "itemId", item(shop, order, 0)).ok().id();
    shop.owner().api().put("/admin/issues/" + claim + "/decision", "solution", "exchange", "amount", 20, "answer", "Sorry").refused(400);
    shop.owner().api().put("/admin/issues/" + claim + "/decision", "solution", "exchange", "answer", "We bring your shirt tomorrow").ok();
    assertThat(nusrat.api().get("/users/me/credits").ok().<List<Number>>read("$[*].amount").stream().mapToInt(Number::intValue)).containsExactly(20);
    assertThat(shop.seenByOffice(order).money("$.money.due")).isEqualByComparingTo("0");
  }

  /** Something about the whole order can only be answered, or be a credit. */
  @Test
  void withoutAPieceThereIsNoMoney() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.deliveredOrder(customer);
    UUID report = customer.api().post("/orders/" + order + "/issues", "type", "late", "description", "It came too late").ok().id();
    shop.owner().api().put("/admin/issues/" + report + "/decision", "solution", "money", "amount", 10, "answer", "Sorry").refused(400);
    shop.owner().api().put("/admin/issues/" + report + "/decision", "solution", "nothing", "answer", "We are sorry, and give you a credit").ok();
    assertThat(customer.api().get("/orders/issues/mine").ok().text("$[0].status")).isEqualTo("rejected");
    customer.api().put("/orders/issues/" + report + "/worth", "customerPrice", 1, "ageMonths", 1).refused(400);
  }

  // ── Cuts from a pay ──────────────────────────────────────────────────────────

  /** OW-03: the person sees the record and answers, then the owner decides in writing. Never more than the loss. */
  @Test
  void nobodyLosesPayWithoutAnAnswerFirst() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.deliveredOrder(customer);
    UUID claim = customer.api().post("/orders/" + order + "/issues", "type", "damage", "description", "Burned", "itemId", item(shop, order, 0)).ok().id();
    var owner = shop.owner().api();
    var record = Api.fields("workerId", shop.ironer().id(), "issueId", claim, "loss", 200, "record", "The shirt was burned at the ironing");
    shop.operations().api().post("/admin/pay-cuts", record).refused(403);
    // Switched off until the owner allows it
    owner.post("/admin/pay-cuts", record).refused(400);
    var numbers = new HashMap<>(owner.get("/admin/numbers").ok().<Map<String, Object>>read("$"));
    assertThat(numbers).containsEntry("payCutsAllowed", false);
    numbers.remove("changes");
    numbers.putAll(Map.of("payCutsAllowed", true, "reason", "The lawyer has read the rules"));
    shop.accounts().api().put("/admin/numbers", numbers).refused(400);
    owner.put("/admin/numbers", numbers).ok();
    UUID cut = owner.post("/admin/pay-cuts", record).ok().id();
    owner.post("/admin/pay-cuts", record).refused(400);
    owner.put("/admin/pay-cuts/" + cut, "amount", 100, "text", "Half").refused(400); // not answered yet
    assertThatThrownBy(() -> db.update("update pay_cuts set decision = 'cut', cut_amount = 100, decision_text = 'x', decided_by = opened_by, decided_at = now() where id = ?", cut))
        .isInstanceOf(DataAccessException.class).hasMessageContaining("worker_answers_first");

    shop.packer().api().put("/users/me/pay-cuts/" + cut, "text", "Not me").refused(404);
    assertThat(shop.ironer().api().get("/users/me/pay-cuts").ok().<List<String>>read("$[*].id")).contains(cut.toString());
    shop.ironer().api().put("/users/me/pay-cuts/" + cut, "text", "The iron was broken since Monday").ok();
    assertThat(kindOf(shop.owner(), shop.ironer().name() + " has answered")).isEqualTo("decide");
    assertThat(owner.get("/admin/decisions").ok().<List<String>>read("$.cuts[*].id")).contains(cut.toString());
    owner.put("/admin/pay-cuts/" + cut, "amount", 201, "text", "More than the loss").refused(400);
    owner.put("/admin/pay-cuts/" + cut, "amount", 50, "text", "The iron was reported late").ok();
    assertThat(kindOf(shop.accounts(), "Less pay for " + shop.ironer().name())).isEqualTo("staff_pay");
    owner.put("/admin/pay-cuts/" + cut, "amount", 0, "text", "Changed my mind").refused(400);
    assertThat(shop.accounts().api().get("/admin/pay-cuts").ok().<List<String>>read("$[*].id")).contains(cut.toString());
    assertThat(shop.ironer().api().get("/users/me/pay-cuts").ok().text("$[0].decision")).isEqualTo("The iron was reported late");
    // The accounts admin pays so much less
    String today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Dhaka")).toString();
    var wage = shop.accounts().api().get("/admin/wages?from=" + today + "&until=" + today).ok();
    String mine = "$[?(@.personId == '" + shop.ironer().id() + "')].";
    assertThat(wage.<List<Object>>read(mine + "cut")).hasSize(1).allSatisfy(one -> assertThat(new java.math.BigDecimal(one.toString())).isGreaterThanOrEqualTo(new java.math.BigDecimal("50")));
  }

  // ── Small steps ──────────────────────────────────────────────────────────────

  private static Api.Answer pay(Api accounts, UUID claim, int amount) {
    return accounts.post("/admin/issues/" + claim + "/payments", "amount", amount, "method", "bkash", "transactionId", "CLAI7" + claim.toString().substring(0, 5), "reason", "Burned suit");
  }

  private List<String> problems(Shop shop, UUID order) {
    return shop.operations().api().get("/admin/problems").ok().read("$[?(@.orderId == '" + order + "')].kind");
  }

  private static String item(Shop shop, UUID order, int line) {
    return shop.seenByOffice(order).text("$.items[" + line + "].id");
  }

  private static String piece(Shop shop, UUID order, String clothing) {
    List<String> ids = shop.seenOnBoard(order).read("$.parts[*].lines[?(@.clothing == '" + clothing + "')].pieces[*].id");
    return ids.get(0);
  }

  private String mark(String piece) {
    return db.queryForObject("select mark from pieces where id = ?::uuid", String.class, piece);
  }

  private void missingFor(String piece, int hours) {
    db.update("update pieces set missing_since = now() - make_interval(hours => ?) where id = ?::uuid", hours, piece);
  }

  private void broughtBefore(UUID order, int hours) {
    db.update("update stops set finished_at = now() - make_interval(hours => ?) where order_id = ? and kind = 'delivery'", hours, order);
  }

  private static byte[] photo() throws IOException {
    var out = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB), "png", out);
    return out.toByteArray();
  }
}
