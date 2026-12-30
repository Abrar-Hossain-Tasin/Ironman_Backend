package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.model.UserRole;
import com.ironman.service.ConditionService;
import com.ironman.support.Api;
import com.ironman.support.Api.Answer;
import com.ironman.support.Person;
import com.ironman.support.Shop;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;

/** Every single piece: its tag, its condition, its question, its way back, and where it is. */
class PieceTest extends ApiTest {
  @Autowired
  private ConditionService conditions;

  // ── Tags ─────────────────────────────────────────────────────────────────────

  /** ST-02: a loose shirt finds its order by its number. */
  @Test
  void everyPieceHasATagThatFindsItsOrder() {
    var shop = shop();
    UUID order = shop.inTheShop(customer(), shop.item(3, "Shirt", "Iron"));
    UUID other = shop.inTheShop(customer(), shop.item(2, "Shirt", "Iron"));
    List<Integer> tags = shop.open(order, 3).ok().read("$.parts[*].lines[*].pieces[*].tag");
    List<Integer> others = shop.open(other, 2).ok().read("$.parts[*].lines[*].pieces[*].tag");
    assertThat(tags).hasSize(3).doesNotHaveDuplicates().doesNotContainNull().doesNotContainAnyElementsOf(others);

    var found = shop.ironer().api().get("/shop/tags/" + tags.get(1)).ok();
    assertThat(found.text("$.order.orderId")).isEqualTo(order.toString());
    assertThat(found.text("$.place")).isEqualTo("sorted");
    assertThat(found.text()).doesNotContain("House 7", "total");

    // The tag is broken, so another one is taken
    String piece = found.text("$.pieceId");
    shop.shiftLead().api().put("/shop/pieces/" + piece + "/tag", "number", others.get(0)).refused(400);
    int free = 50_000 + tags.get(0);
    shop.shiftLead().api().put("/shop/pieces/" + piece + "/tag", "number", free).ok();
    shop.packer().api().get("/shop/tags/" + tags.get(1)).refused(404);

    shop.pack(order);
    shop.packer().api().get("/shop/tags/" + free).refused(404); // the tag is off, and somebody else can have it
  }

  // ── Condition and photos ─────────────────────────────────────────────────────

  /** ST-03: a month later the photo still shows who took it, when, and that this was before the work. */
  @Test
  void theConditionBeforeTheWorkIsProofAndLaterFindingsAreNot() {
    var shop = shop();
    var nusrat = customer();
    UUID order = shop.inTheShop(nusrat, shop.item(1, "Saree", "Wash+Iron"), shop.item(1, "Shirt", "Wash+Iron"));
    shop.open(order, 1, 1).ok();
    String saree = piece(shop, order, "Saree");
    var expert = shop.stainExpert().api();
    shop.ironer().api().post("/shop/pieces/" + saree + "/condition", "marks", List.of("hole")).refused(404);
    shop.packer().api().post("/shop/pieces/" + saree + "/condition", "marks", List.of("hole")).refused(400);
    expert.post("/shop/pieces/" + saree + "/condition").refused(400);
    expert.post("/shop/pieces/" + saree + "/condition", "marks", List.of("other")).refused(400); // U19: something else, but what?
    assertThat(onBoard(shop, order, "Saree", "needsPhoto")).isEqualTo("true");
    expert.post("/shop/pieces/" + saree + "/condition", "marks", List.of("old_stain"), "care", "low_heat", "note", "Left sleeve").ok();
    expert.upload("/shop/pieces/" + saree + "/photos", photo("png"), Instant.now()).ok();
    assertThat(onBoard(shop, order, "Saree", "needsPhoto")).isEqualTo("false");
    assertThat(shop.seenOnBoard(order).<List<String>>read("$.parts[*].lines[*].pieces[*].seen[*].by")).containsExactly(shop.stainExpert().name());

    var seen = shop.seenBy(nusrat, order);
    assertThat(seen.text("$.pieceNotes[0].marks[0]")).isEqualTo("old_stain");
    assertThat(seen.<List<Object>>read("$.pieceNotes[0].photos[*].takenBy")).containsOnlyNulls();
    assertThat(shop.seenByOffice(order).text("$.pieceNotes[0].photos[0].takenBy")).isEqualTo(shop.stainExpert().name());
    String photo = seen.text("$.pieceNotes[0].photos[0].id");
    var picture = nusrat.api().get("/photos/" + photo).ok();
    assertThat(picture.headers().firstValue("Content-Type")).contains("image/jpeg");
    assertThat(picture.body()[0]).isEqualTo((byte) 0xFF);
    shop.packer().api().get("/photos/" + photo).ok();
    customer().api().get("/photos/" + photo).refused(404);
    shop.otherDelivery().api().get("/photos/" + photo).refused(404);
    visitor().get("/photos/" + photo).refused(401);
    assertThat(nusrat.api().get("/notifications").ok().text()).contains("Photos of your clothes");

    UUID part = shop.part(order, "laundry");
    shop.next(part, "sorted").ok();
    shop.next(part, "cleaning").ok();
    var work = shop.ironer().api().get("/shop/my-work").ok(); // Babu sees the sign
    assertThat(work.<List<String>>read("$[?(@.orderId=='" + order + "')].parts[*].lines[*].pieces[?(@.id=='" + saree + "')].care")).containsExactly("low_heat");
    shop.ironer().api().post("/shop/pieces/" + saree + "/condition", "marks", List.of("tear")).ok();
    shop.ironer().api().upload("/shop/pieces/" + saree + "/photos", photo("jpg"), Instant.now().minusSeconds(60)).ok();
    var after = shop.seenByOffice(order);
    assertThat(after.<List<String>>read("$.pieceNotes[0].marks")).containsExactly("old_stain");
    assertThat(after.text("$.pieceNotes[0].foundInWork[0]")).isEqualTo("Tear, " + shop.ironer().name());
    assertThat(shop.seenBy(nusrat, order).<List<Object>>read("$.pieceNotes[0].foundInWork")).isEmpty();
    assertThat(shop.seenBy(nusrat, order).<List<Object>>read("$.pieceNotes[0].photos")).hasSize(1);
    assertThat(shop.operations().api().get("/notifications").ok().text()).contains("Tear. Seen by " + shop.ironer().name() + " during the work");

    // The office talks to her first. Then she reads its words and sees the photo, but never what the shop wrote for itself
    var office = shop.operations().api();
    String found = after.<List<String>>read("$.pieceNotes[0].photos[?(@.purpose == 'found')].id").get(0);
    nusrat.api().get("/photos/" + found).refused(404);
    assertThat(toCall(shop, order)).containsExactly(nusrat.name());
    assertThat(after.<Boolean>read("$.pieceNotes[0].toTell")).isTrue();
    office.post("/admin/pieces/" + saree + "/told", "told", true).refused(400);
    office.post("/admin/pieces/" + saree + "/told", "told", true, "words", "A small tear at the border. We sew it for free.").ok();
    assertThat(toCall(shop, order)).isEmpty();
    office.post("/admin/pieces/" + saree + "/told", "told", true, "words", "Once more").refused(400);
    var reads = shop.seenBy(nusrat, order);
    assertThat(reads.<List<String>>read("$.pieceNotes[0].told[*].words")).containsExactly("A small tear at the border. We sew it for free.");
    assertThat(reads.<List<Object>>read("$.pieceNotes[0].told[*].by")).containsOnlyNulls();
    assertThat(reads.<List<Object>>read("$.pieceNotes[0].foundInWork")).isEmpty();
    assertThat(reads.<List<Object>>read("$.pieceNotes[0].photos")).hasSize(2);
    nusrat.api().get("/photos/" + found).ok();
    assertThat(nusrat.api().get("/notifications").ok().text()).contains("What we told you on the phone");
    // Something new is a new call. If there is nothing to tell, only the office reads why
    shop.ironer().api().post("/shop/pieces/" + saree + "/condition", "note", "Label is loose").ok();
    assertThat(toCall(shop, order)).hasSize(1);
    office.post("/admin/pieces/" + saree + "/told", "told", false, "words", "Only the washing label").ok();
    assertThat(toCall(shop, order)).isEmpty();
    assertThat(shop.seenBy(nusrat, order).<List<String>>read("$.pieceNotes[0].told[*].words")).hasSize(1);
    assertThat(shop.seenByOffice(order).<List<String>>read("$.pieceNotes[0].told[*].words")).hasSize(2);
    assertThat(refusedBy("update finding_decisions set words = 'Nothing' where piece_id = ?::uuid", saree)).isNotEmpty();

    // The database itself does not take a condition from after the beginning for proof
    assertThat(refusedBy("insert into piece_conditions (piece_id, note, recorded_by, recorded_at) values (?::uuid, 'It was like that before', ?, now() + interval '1 minute')",
        saree, shop.ironer().id())).contains("The work on this piece had begun");
    assertThat(refusedBy("update piece_conditions set note = 'Right sleeve' where piece_id = ?::uuid", saree)).isNotEmpty();
  }

  /** A mark or a photo on the wrong piece. Whoever made it takes it back at once, and nobody else can. */
  @Test
  void aWrongMarkIsTakenBackByWhoeverMadeIt() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.inTheShop(customer, shop.item(1, "Shirt", "Wash+Iron"));
    shop.open(order, 1).ok();
    String shirt = piece(shop, order, "Shirt");
    var expert = shop.stainExpert().api();
    String path = "/shop/pieces/" + shirt;
    expert.post(path + "/condition", "marks", List.of("hole")).ok();
    expert.upload(path + "/photos", photo("png"), Instant.now()).ok();
    var fresh = shop.seenOnBoard(order).<List<Map<String, Object>>>read("$.parts[*].lines[*].pieces[*].fresh[*]");
    assertThat(fresh).hasSize(2);
    String mark = fresh.stream().filter(one -> !(Boolean) one.get("photo")).findFirst().orElseThrow().get("id").toString();
    String photo = fresh.stream().filter(one -> (Boolean) one.get("photo")).findFirst().orElseThrow().get("id").toString();
    shop.shiftLead().api().post(path + "/condition/" + mark + "/wrong").refused(400);
    expert.post(path + "/condition/" + mark + "/wrong").ok();
    expert.post(path + "/condition/" + mark + "/wrong").refused(404);
    assertThat(shop.seenOnBoard(order).<List<String>>read("$.parts[*].lines[*].pieces[*].marks[*]")).isEmpty();
    assertThat(shop.seenBy(customer, order).text()).doesNotContain("\"hole\"");

    // The customer sees the photo beside the question, so it stays
    expert.post(path + "/question", "text", "Shall we try it?").ok();
    expert.post(path + "/photos/" + photo + "/wrong").refused(400);
    expert.upload(path + "/photos", photo("jpg"), Instant.now()).ok();
    expert.post(path + "/photos/" + photo + "/wrong").ok();
    customer.api().get("/photos/" + photo).refused(404);
    assertThat(refusedBy("update piece_conditions set struck_at = null where piece_id = ?::uuid", shirt)).isNotEmpty();
  }

  /** The customers whom somebody has to call about this order. */
  private static List<String> toCall(Shop shop, UUID order) {
    return shop.operations().api().get("/admin/problems").ok().read("$[?(@.kind == 'found_not_told' && @.orderId == '" + order + "')].person");
  }

  @Test
  void onlyRealPicturesAreKept() {
    var shop = shop();
    UUID order = shop.inTheShop(customer(), shop.item(1, "Shirt", "Iron"));
    shop.open(order, 1).ok();
    String piece = piece(shop, order, "Shirt");
    var expert = shop.stainExpert().api();
    expert.upload("/shop/pieces/" + piece + "/photos", "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8), Instant.now()).refused(400);
    expert.upload("/shop/pieces/" + piece + "/photos", photo("gif"), Instant.now()).refused(400);
    expert.upload("/shop/pieces/" + piece + "/photos", new byte[7 * 1024 * 1024], Instant.now()).refused(400);
    expert.post("/shop/pieces/" + piece + "/photos").refused(400);
    assertThat(db.queryForObject("select count(*) from photos where order_id = ?", Integer.class, order)).isZero();
  }

  // ── Questions about stains ───────────────────────────────────────────────────

  /** ST-04 and CU-14: the suit shows "waiting for the customer" and cannot go into work. */
  @Test
  void aRiskyStainWaitsForTheCustomersAnswer() {
    var shop = shop();
    var imran = customer();
    UUID order = shop.inTheShop(imran, shop.item(1, "Suit (coat and trousers)", "Dry Clean"));
    shop.open(order, 1).ok();
    UUID part = shop.part(order, "dry_cleaning");
    String suit = piece(shop, order, "Suit (coat and trousers)");
    assertThat(shop.stainExpert().api().get("/shop/stains").ok().<List<String>>read("$[*].orderId")).contains(order.toString());
    shop.packer().api().post("/shop/pieces/" + suit + "/question", "text", "May we?").refused(403);
    // The customer has to see what the question is about
    assertThat(shop.stainExpert().api().post("/shop/pieces/" + suit + "/question", "text", "May we?").refused(400).text("$.detail")).contains("take a photo");
    photographed(shop, suit);
    shop.stainExpert().api().post("/shop/pieces/" + suit + "/question", "text", "The stain is old. Shall we try a stronger cleaner?").ok();
    shop.stainExpert().api().post("/shop/pieces/" + suit + "/question", "text", "And the other stain?").refused(400);
    shop.next(part, "sorted").refused(400);
    assertThat(places(order)).containsExactly("1 waiting_for_customer");
    waitUntil(() -> outbox.smsTo(imran.phone()).stream().anyMatch(sms -> sms.text().contains("Shall we try a stronger cleaner?")));

    String question = shop.seenBy(imran, order).text("$.pieceNotes[0].question.id");
    customer().api().post("/orders/" + order + "/questions/" + question + "/answer", "yes", true).refused(404);
    imran.api().post("/orders/" + order + "/questions/" + question + "/answer", "yes", false).ok();
    imran.api().post("/orders/" + order + "/questions/" + question + "/answer", "yes", true).refused(400);
    assertThat(shop.stainExpert().api().get("/notifications").ok().text()).contains("The customer says no. Please clean it gently");
    assertThat(onBoard(shop, order, "Suit (coat and trousers)", "question.answer")).isEqualTo("no");
    shop.next(part, "sorted").ok();
  }

  @Test
  void theOtherShirtsGoOnAndTheOneWithTheQuestionFollows() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.inTheShop(customer, shop.item(4, "Shirt", "Wash+Iron"));
    shop.open(order, 4).ok();
    UUID part = shop.part(order, "laundry");
    String shirt = piece(shop, order, "Shirt");
    photographed(shop, shirt);
    shop.shiftLead().api().post("/shop/pieces/" + shirt + "/question", "text", "Shall we try?").ok();
    shop.next(part, "sorted").ok();
    shop.next(part, "cleaning").ok();
    shop.stainExpert().api().upload("/shop/pieces/" + shirt + "/photos", photo("jpg"), Instant.now()).ok(); // it still lies there untouched
    assertThat(shop.seenBy(customer, order).<List<Object>>read("$.pieceNotes[0].photos")).hasSize(2);
    shop.next(part, "ironing").ok();
    assertThat(shop.check(shop.packer(), part, true, 0).refused(400).text()).contains("load the page again");
    answer(shop.operations(), shop, order, true);
    assertThat(places(order)).containsExactlyInAnyOrder("3 final_check", "1 cleaning");

    var washer = staff(UserRole.washer).api();
    assertThat(washer.get("/shop/single-pieces").ok().<List<String>>read("$[*].piece.id")).contains(shirt); // it is washed alone
    var expert = shop.stainExpert().api();
    expert.post("/shop/pieces/" + shirt + "/done", "from", "again_ironing").refused(400);
    shop.packer().api().post("/shop/pieces/" + shirt + "/done", "from", "again_cleaning").refused(403);
    expert.post("/shop/pieces/" + shirt + "/done", "from", "again_cleaning").ok();
    expert.post("/shop/pieces/" + shirt + "/done", "from", "again_cleaning").refused(400); // a second tap
    assertThat(places(order)).containsExactlyInAnyOrder("3 final_check", "1 ironing");
    // U22: the stain expert cleans. Nobody has ironed it
    assertThat(expert.post("/shop/pieces/" + shirt + "/done", "from", "again_ironing").refused(400).text("$.detail")).contains("or the shift lead says that this piece is ironed");
    staff(UserRole.ironer).api().post("/shop/pieces/" + shirt + "/done", "from", "again_ironing").refused(404);
    washer.post("/shop/pieces/" + shirt + "/done", "from", "again_ironing").refused(404);
    assertThat(shop.ironer().api().get("/shop/single-pieces").ok().<List<String>>read("$[*].piece.id")).contains(shirt);
    shop.ironer().api().post("/shop/pieces/" + shirt + "/done", "from", "again_ironing").ok();
    shop.ready(part).ok();
    assertThat(shop.seenByOffice(order).text("$.status")).isEqualTo("delivery_planned");
  }

  @Test
  void withoutAnAnswerItIsCleanedGently() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.inTheShop(customer, shop.item(1, "Shirt", "Wash"));
    shop.open(order, 1).ok();
    shop.stainExpert().api().post("/shop/pieces/" + photographed(shop, piece(shop, order, "Shirt")) + "/question", "text", "Shall we try?").ok();
    String question = shop.seenBy(customer, order).text("$.pieceNotes[0].question.id");
    assertThat(db.queryForObject("select answer_due_at = ((now() at time zone 'Asia/Dhaka')::date + 2)::timestamp at time zone 'Asia/Dhaka' from piece_questions where id = ?::uuid",
        Boolean.class, question)).isTrue(); // the end of the next day
    conditions.endQuestions();
    assertThat(shop.seenBy(customer, order).text("$.pieceNotes[0].question.answer")).isNull(); // there is still time
    conditions.endQuestion(UUID.fromString(question));
    conditions.endQuestion(UUID.fromString(question));
    assertThat(shop.seenBy(customer, order).text("$.pieceNotes[0].question.answer")).isEqualTo("no_answer");
    assertThat(customer.api().get("/notifications").ok().text()).containsOnlyOnce("We had no answer");
    shop.next(shop.part(order, "laundry"), "sorted").ok();
  }

  /** It comes back untouched, is not on the bill, and nothing else gets dearer by that. */
  @Test
  void aRefusedPieceCostsNothing() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.inTheShop(customer, shop.item(1, "Saree", "Dry Clean"), shop.item(4, "Shirt", "Iron")); // 250 + 80 = 330, free delivery
    shop.open(order, 1, 4).ok();
    String saree = piece(shop, order, "Saree");
    shop.stainExpert().api().post("/shop/pieces/" + saree + "/refuse", "text", "").refused(400);
    assertThat(shop.stainExpert().api().post("/shop/pieces/" + saree + "/refuse", "text", "The silk is too old").refused(400).text("$.detail")).contains("take a photo");
    photographed(shop, saree);
    shop.stainExpert().api().post("/shop/pieces/" + saree + "/refuse", "text", "The silk is too old").ok();
    shop.stainExpert().api().post("/shop/pieces/" + saree + "/refuse", "text", "The silk is too old").refused(400);
    var seen = shop.seenBy(customer, order);
    assertThat(seen.money("$.totalAmount")).isEqualByComparingTo("80"); // the delivery stays free
    assertThat(seen.text("$.pieceNotes[0].refused")).isEqualTo("The silk is too old");
    assertThat(shop.packer().api().get("/shop/single-pieces").ok().<List<String>>read("$[*].piece.id")).contains(saree); // he keeps it until the parcel
    assertThat(shop.ironer().api().get("/shop/single-pieces").ok().<List<String>>read("$[*].piece.id")).doesNotContain(saree);
    shop.pack(order);
    assertThat(shop.packer().api().get("/shop/single-pieces").ok().<List<String>>read("$[*].piece.id")).doesNotContain(saree);
    assertThat(shop.packer().api().get("/shop/parcels").ok().<List<Integer>>read("$[?(@.orderId=='" + order + "')].pieces")).containsExactly(5);

    UUID only = shop.inTheShop(customer(), shop.item(1, "Saree", "Dry Clean"));
    shop.open(only, 1).ok();
    shop.shiftLead().api().post("/shop/pieces/" + photographed(shop, piece(shop, only, "Saree")) + "/refuse", "text", "Too old").ok();
    assertThat(shop.seenByOffice(only).money("$.totalAmount")).isEqualByComparingTo("0"); // nothing was done at all
    shop.next(shop.part(only, "dry_cleaning"), "sorted").ok(); // straight to the packer
    shop.ready(shop.part(only, "dry_cleaning")).ok();
  }

  /** The jacket goes back untouched, and the saree still waits for the customer's answer. So nothing goes to the packer yet. */
  @Test
  void anOrderWaitsForTheAnswerEvenIfTheOtherPieceIsRefused() {
    var shop = shop();
    UUID order = shop.inTheShop(customer(), shop.item(1, "Saree", "Dry Clean"), shop.item(1, "Suit (coat and trousers)", "Dry Clean"));
    shop.open(order, 1, 1).ok();
    UUID part = shop.part(order, "dry_cleaning");
    var expert = shop.stainExpert().api();
    expert.post("/shop/pieces/" + photographed(shop, piece(shop, order, "Saree")) + "/question", "text", "The stain is old. Shall we try?").ok();
    expert.post("/shop/pieces/" + photographed(shop, piece(shop, order, "Suit (coat and trousers)")) + "/refuse", "text", "We do not clean this material").ok();
    assertThat(shop.next(part, "sorted").refused(400).text("$.detail")).contains("waits for the customer's answer");
    assertThat(shop.seenByOffice(order).text("$.status")).isEqualTo("sorted");

    answer(shop.operations(), shop, order, true);
    shop.next(part, "sorted").ok();
    assertThat(shop.seenByOffice(order).text("$.status")).isEqualTo("cleaning"); // the saree has not missed its work
  }

  // ── The final check and the pay count ────────────────────────────────────────

  /** ST-08: the list and Shafiq's notebook show the same number. */
  @Test
  void theIronerIsPaidForWhatThePackerAccepts() {
    var shop = shop();
    var shafiq = staff(UserRole.ironer);
    UUID order = shop.inTheShop(customer(), shop.item(3, "Jacket", "Iron"));
    shop.open(order, 3).ok();
    UUID part = shop.part(order, "laundry");
    shop.shiftLead().api().post("/shop/parts/" + part + "/next", "from", "sorted", "ironerId", shafiq.id()).ok();
    shafiq.api().post("/shop/parts/" + part + "/ironed").ok();
    List<String> jackets = pieces(shop, order, "Jacket");
    assertThat(shafiq.api().get("/shop/my-count").ok().<Integer>read("$.atThePacker")).isEqualTo(3);
    var packer = shop.packer().api();
    packer.post("/shop/pieces/" + jackets.get(0) + "/send-back", "to", "ironing", "reason", "A crease").refused(400); // whose fault?
    packer.post("/shop/pieces/" + jackets.get(0) + "/send-back", "to", "sorted", "reason", "A crease", "ironerAtFault", true).refused(400);
    packer.post("/shop/pieces/" + jackets.get(0) + "/send-back", "to", "ironing", "reason", "A crease", "ironerAtFault", true).ok();
    packer.post("/shop/pieces/" + jackets.get(1) + "/send-back", "to", "ironing", "reason", "Hanger, not fold", "ironerAtFault", false).ok();
    packer.post("/shop/pieces/" + jackets.get(1) + "/send-back", "to", "ironing", "reason", "Again", "ironerAtFault", false).refused(400);
    assertThat(shafiq.api().get("/notifications").ok().text()).contains("A crease");
    assertThat(shafiq.api().get("/shop/single-pieces").ok().<List<String>>read("$[*].piece.sentBack.reason")).containsExactlyInAnyOrder("A crease", "Hanger, not fold");
    // T14: on the card stands whether the first ironing is paid
    assertThat(shafiq.api().get("/shop/single-pieces").ok().<List<Boolean>>read("$[?(@.piece.id=='" + jackets.get(0) + "')].piece.sentBack.paid")).containsExactly(false);
    assertThat(shafiq.api().get("/shop/single-pieces").ok().<List<Boolean>>read("$[?(@.piece.id=='" + jackets.get(1) + "')].piece.sentBack.paid")).containsExactly(true);
    // T26: the message knows the piece, and the piece opens by itself. Nobody else's ironer sees it
    assertThat(shafiq.api().get("/notifications").ok().<List<String>>read("$..pieceId")).contains(jackets.get(0), jackets.get(1));
    var opened = shafiq.api().get("/shop/pieces/" + jackets.get(0)).ok();
    assertThat(opened.text("$.pieceId")).isEqualTo(jackets.get(0));
    assertThat(opened.text("$.order.orderId")).isEqualTo(order.toString());
    staff(UserRole.ironer).api().get("/shop/pieces/" + jackets.get(0)).refused(404);
    customer().api().get("/shop/pieces/" + jackets.get(0)).refused(403);
    shop.packer().api().get("/shop/pieces/" + jackets.get(0)).ok();
    jackets.subList(0, 2).forEach(id -> shafiq.api().post("/shop/pieces/" + id + "/done", "from", "again_ironing").ok());
    shop.ready(part).ok();

    var count = shafiq.api().get("/shop/my-count").ok();
    assertThat(count.<Integer>read("$.pieces")).isEqualTo(4); // three good ones, and one that was not his fault
    assertThat(count.<Integer>read("$.sentBack")).isEqualTo(1);
    // T14: cloth, pieces, rate and taka. The lines add up to the total
    assertThat(count.<List<String>>read("$.lines[*].clothing")).containsOnly("Jacket");
    assertThat(count.<List<Integer>>read("$.lines[*].pieces").stream().mapToInt(Integer::intValue).sum()).isEqualTo(4);
    assertThat(count.<List<Number>>read("$.lines[*].amount").stream().filter(java.util.Objects::nonNull).mapToDouble(Number::doubleValue).sum())
        .isEqualTo(count.money("$.amount").doubleValue());
    assertThat(shop.packer().api().get("/shop/ironing").ok().<List<Object>>read("$[?(@.ironerId=='" + shafiq.id() + "')].lines[*]")).isEmpty(); // no pay of others
    assertThat(shafiq.api().get("/shop/my-count/day").ok().<List<Object>>read("$[*]")).hasSize(5);
    assertThat(shop.packer().api().get("/shop/ironing").ok().<List<Integer>>read("$[?(@.ironerId=='" + shafiq.id() + "')].pieces")).containsExactly(4);
    assertThat(shop.packer().api().get("/shop/ironing").ok().<List<Object>>read("$[?(@.ironerId=='" + shafiq.id() + "')].amount")).containsOnlyNulls();

    // From the parcel it goes back once more, and this time it is a new ironing
    assertThat(packer.get("/shop/orders/" + order).ok().<List<Boolean>>read("$.parts[*].lines[*].pieces[*].packed")).containsExactly(true, true, true);
    packer.post("/shop/pieces/" + jackets.get(2) + "/send-back", "to", "ironing", "reason", "A scorch mark", "ironerAtFault", true).ok();
    assertThat(shop.seenByOffice(order).text("$.status")).isEqualTo("final_check");
    assertThat(shafiq.api().get("/shop/my-count").ok().<Integer>read("$.pieces")).isEqualTo(3);
    shafiq.api().post("/shop/pieces/" + jackets.get(2) + "/done", "from", "again_ironing").ok();
    shop.ready(part).ok();
    assertThat(shafiq.api().get("/shop/my-count").ok().<Integer>read("$.pieces")).isEqualTo(4);
    assertThat(shop.seenByOffice(order).text("$.status")).isEqualTo("delivery_planned");
  }

  /** T24: three taps on single pieces that had no way back. The pay is the same as if nothing had happened. */
  @Test
  void aWrongTapOnASinglePieceIsTakenBack() {
    var shop = shop();
    var shafiq = staff(UserRole.ironer);
    UUID order = shop.inTheShop(customer(), shop.item(2, "Jacket", "Wash+Iron"));
    shop.open(order, 2).ok();
    UUID part = shop.part(order, "laundry");
    shop.next(part, "sorted").ok();
    shop.shiftLead().api().post("/shop/parts/" + part + "/next", "from", "cleaning", "ironerId", shafiq.id()).ok();
    shafiq.api().post("/shop/parts/" + part + "/ironed").ok();
    String jacket = pieces(shop, order, "Jacket").get(0);
    var packer = shop.packer().api();

    // The packer took the wrong one
    packer.post("/shop/pieces/" + jacket + "/send-back", "to", "ironing", "reason", "A crease", "ironerAtFault", true).ok();
    assertThat(justTapped(packer, "checks/just-sent-back")).containsExactly(jacket);
    staff(UserRole.packer).api().post("/shop/pieces/" + jacket + "/send-back/undo").refused(400); // not that person's tap
    packer.post("/shop/pieces/" + jacket + "/send-back/undo").ok();
    packer.post("/shop/pieces/" + jacket + "/send-back/undo").refused(400);
    assertThat(shafiq.api().get("/shop/single-pieces").ok().<List<Object>>read("$[*]")).isEmpty();
    assertThat(shafiq.api().get("/notifications").ok().text()).contains("Not yours any more", "sent back by mistake");
    assertThat(shafiq.api().get("/shop/my-count").ok().<Integer>read("$.sentBack")).isZero();

    // The ironer tapped "Ironed" on a piece that still lies there
    packer.post("/shop/pieces/" + jacket + "/send-back", "to", "ironing", "reason", "A crease", "ironerAtFault", false).ok();
    shafiq.api().post("/shop/pieces/" + jacket + "/done", "from", "again_ironing").ok();
    packer.post("/shop/pieces/" + jacket + "/send-back/undo").refused(400); // the ironer has done it already
    assertThat(justTapped(packer, "checks/just-sent-back")).isEmpty();
    assertThat(justTapped(shafiq.api(), "single-pieces/just-done")).containsExactly(jacket);
    staff(UserRole.ironer).api().post("/shop/pieces/" + jacket + "/done/undo").refused(400);
    shafiq.api().post("/shop/pieces/" + jacket + "/done/undo").ok();
    shafiq.api().post("/shop/pieces/" + jacket + "/done/undo").refused(400);
    assertThat(shafiq.api().get("/shop/single-pieces").ok().<List<String>>read("$[*].piece.mark")).containsExactly("again_ironing");
    shafiq.api().post("/shop/pieces/" + jacket + "/done", "from", "again_ironing").ok();
    shop.check(shop.packer(), part, false, 0).ok(); // it lies on the table of the packer
    assertThat(justTapped(shafiq.api(), "single-pieces/just-done")).isEmpty();
    shafiq.api().post("/shop/pieces/" + jacket + "/done/undo").refused(400);
    shop.ready(part).ok();
    assertThat(shafiq.api().get("/shop/my-count").ok().<Integer>read("$.pieces")).isEqualTo(3); // two, and one that was not his fault

    // Out of the parcel, with and without the ironer's fault: "Ready" pays each ironing once
    for (boolean fault : new boolean[] {true, false}) {
      packer.post("/shop/pieces/" + jacket + "/send-back", "to", "cleaning", "reason", "It smells", "ironerAtFault", fault).ok();
      packer.post("/shop/pieces/" + jacket + "/send-back/undo").ok();
      assertThat(shop.seenByOffice(order).text("$.status")).isEqualTo("final_check");
      shop.ready(part).ok();
      assertThat(shafiq.api().get("/shop/my-count").ok().<Integer>read("$.pieces")).as("fault: " + fault).isEqualTo(3);
      assertThat(shafiq.api().get("/shop/my-count").ok().<Integer>read("$.sentBack")).isZero();
      assertThat(shop.seenByOffice(order).text("$.status")).isEqualTo("delivery_planned");
    }

    // "Cleaned" on a single piece gave it to the ironer
    packer.post("/shop/pieces/" + jacket + "/send-back", "to", "cleaning", "reason", "It smells", "ironerAtFault", false).ok();
    shop.shiftLead().api().post("/shop/pieces/" + jacket + "/done", "from", "again_cleaning").ok();
    shop.shiftLead().api().post("/shop/pieces/" + jacket + "/done/undo").ok();
    assertThat(shop.seenOnBoard(order).<List<String>>read("$.parts[*].lines[*].pieces[?(@.id=='" + jacket + "')].mark")).containsExactly("again_cleaning");
  }

  /** U1: only what the packer had ticked is ticked again. */
  @Test
  void aPieceThatComesBackIsTickedOnlyIfItWasTickedBefore() {
    var shop = shop();
    UUID order = shop.inTheShop(customer(), shop.item(2, "Jacket", "Iron"));
    shop.open(order, 2).ok();
    UUID part = shop.part(order, "laundry");
    shop.next(part, "sorted").ok();
    shop.next(part, "ironing").ok();
    var packer = shop.packer().api();
    List<String> jackets = pieces(shop, order, "Jacket");
    packer.post("/shop/pieces/" + jackets.get(0) + "/send-back", "to", "ironing", "reason", "A crease", "ironerAtFault", false).ok();
    packer.post("/shop/pieces/" + jackets.get(0) + "/send-back/undo").ok();
    assertThat(arrived(jackets)).isZero();
    shop.check(shop.packer(), part, false, 0).ok();
    var ticked = db.queryForObject("select arrived_at from pieces where id = ?::uuid", java.sql.Timestamp.class, jackets.get(1));
    packer.post("/shop/pieces/" + jackets.get(1) + "/send-back", "to", "ironing", "reason", "A crease", "ironerAtFault", false).ok();
    assertThat(arrived(jackets)).isEqualTo(1);
    packer.post("/shop/pieces/" + jackets.get(1) + "/send-back/undo").ok();
    assertThat(db.queryForObject("select arrived_at from pieces where id = ?::uuid", java.sql.Timestamp.class, jackets.get(1))).isEqualTo(ticked);
  }

  private long arrived(List<String> pieces) {
    return pieces.stream().filter(id -> db.queryForObject("select arrived_at is not null from pieces where id = ?::uuid", Boolean.class, id)).count();
  }

  /** U10: 3 typed for 4. For ten minutes the shift lead opens the bag once more, and the customer hears that all is there. */
  @Test
  void aWrongCountAtTheOpeningIsCountedAgain() {
    var shop = shop();
    var lead = shop.shiftLead().api();
    var customer = customer();
    UUID order = shop.inTheShop(customer, shop.item(4, "Shirt", "Wash+Iron"), shop.item(1, "Saree", "Dry Clean"));
    List<Integer> before = shop.open(order, 3, 1).ok().read("$.parts[*].lines[*].pieces[?(@.mark != 'missing')].tag");
    assertThat(before).hasSize(4);
    String mine = "$[?(@.id=='" + order + "')].bag";
    assertThat(lead.get("/shop/orders/just-opened").ok().<List<String>>read(mine)).hasSize(1);
    var other = staff(UserRole.shift_lead).api();
    assertThat(other.get("/shop/orders/just-opened").ok().<List<String>>read(mine)).isEmpty();
    other.post("/shop/orders/" + order + "/pieces/undo").refused(400); // not that person's count
    shop.ironer().api().post("/shop/orders/" + order + "/pieces/undo").refused(403);

    lead.post("/shop/orders/" + order + "/pieces/undo").ok();
    lead.post("/shop/orders/" + order + "/pieces/undo").refused(400); // a second tap
    assertThat(shop.seenByOffice(order).text("$.status")).isEqualTo("in_shop");
    assertThat(pieces(shop, order, "Shirt")).hasSize(4);
    List<Integer> after = shop.open(order, 4, 1).ok().read("$.parts[*].lines[*].pieces[*].tag");
    assertThat(after).hasSize(5).doesNotContainNull().doesNotHaveDuplicates().containsAll(before); // a tag that hangs on a shirt stays
    assertThat(shop.seenOnBoard(order).<List<String>>read("$.parts[*].lines[*].pieces[*].mark")).containsOnlyNulls();
    assertThat(customer.api().get("/notifications").ok().text()).contains("Another count in the shop", "The count is right after all", "5 pieces are here, as we agreed.");
    assertThat(shop.operations().api().get("/notifications").ok().text()).contains("The count is right after all", shop.shiftLead().name() + " has counted again");
    shop.pack(order);
  }

  /** The other way round: 5 typed for 4. What was too much never was there, and nobody pays for it. */
  @Test
  void whatWasCountedTooMuchIsGoneAfterTheSecondCount() {
    var shop = shop();
    var lead = shop.shiftLead().api();
    UUID order = shop.inTheShop(customer(), shop.item(2, "Shirt", "Iron"));
    var total = shop.seenByOffice(order).money("$.totalAmount");
    shop.open(order, 5).ok();
    lead.post("/shop/orders/" + order + "/pieces/undo").ok();
    shop.open(order, 1).ok(); // and now one is really missing
    assertThat(shop.seenOnBoard(order).<List<String>>read("$.parts[*].lines[*].pieces[*].mark")).containsExactlyInAnyOrder(null, "missing");
    lead.post("/shop/orders/" + order + "/pieces/undo").ok();
    shop.open(order, 2).ok();
    assertThat(shop.seenByOffice(order).money("$.totalAmount")).isEqualByComparingTo(total);
    shop.pack(order);
  }

  @Test
  void theBagStaysOpenOnceSomebodyWorksWithIt() {
    var shop = shop();
    var lead = shop.shiftLead().api();
    UUID begun = shop.inTheShop(customer(), shop.item(1, "Shirt", "Iron"));
    shop.open(begun, 1).ok();
    shop.next(shop.part(begun, "laundry"), "sorted").ok();
    lead.post("/shop/orders/" + begun + "/pieces/undo").refused(400);
    UUID looked = shop.inTheShop(customer(), shop.item(1, "Shirt", "Iron"));
    shop.open(looked, 1).ok();
    photographed(shop, piece(shop, looked, "Shirt"));
    lead.post("/shop/orders/" + looked + "/pieces/undo").refused(400);
    UUID late = shop.inTheShop(customer(), shop.item(1, "Shirt", "Iron"));
    shop.open(late, 1).ok();
    // As if it was eleven minutes ago: a count never changes, so another shift lead stands for it
    staff(UserRole.shift_lead).api().post("/shop/orders/" + late + "/pieces/undo").refused(400);
    UUID bagIsOut = shop.inTheShop(customer(), shop.item(1, "Shirt", "Iron"));
    shop.open(bagIsOut, 1).ok();
    UUID next = shop.book(customer(), shop.item(1, "Shirt", "Iron"));
    var count = shop.count(next, shop.seenByOffice(next).money("$.totalAmount"), 1);
    count.put("bagNumber", shop.seenByOffice(bagIsOut).text("$.bagNumber"));
    shop.delivery().api().post("/delivery/stops/" + shop.pickup(next) + "/count", count).ok();
    assertThat(lead.post("/shop/orders/" + bagIsOut + "/pieces/undo").refused(400).text("$.detail")).contains("out with another order");
  }

  private static List<String> justTapped(Api who, String list) {
    return who.get("/shop/" + list).ok().read("$[*].id");
  }

  @Test
  void theOwnerSetsTheRateAndOldWorkKeepsTheOldOne() {
    var shop = shop();
    var babu = staff(UserRole.ironer);
    UUID pajama = shop.clothing("Pajama");
    ironed(shop, babu, "Pajama", 2);
    assertThat(babu.api().get("/shop/my-count").ok().<Integer>read("$.withoutRate")).isEqualTo(2);
    shop.accounts().api().put("/admin/ironing-rates/" + pajama, "rate", 6, "reason", "First").refused(403);
    shop.owner().api().put("/admin/ironing-rates/" + pajama, "rate", 6, "from", Shop.day(1), "reason", "First").refused(400);
    shop.owner().api().put("/admin/ironing-rates/" + pajama, "rate", 6, "from", Shop.day(-3), "reason", "First").ok(); // fills the gap
    assertThat(babu.api().get("/shop/my-count").ok().money("$.amount")).isEqualByComparingTo("12");
    shop.owner().api().put("/admin/ironing-rates/" + pajama, "rate", 8, "from", Shop.day(-1), "reason", "More").refused(400);
    shop.owner().api().put("/admin/ironing-rates/" + pajama, "rate", 5, "from", Shop.day(-9), "reason", "The days before").ok(); // these had none yet
    assertThat(babu.api().get("/shop/my-count").ok().money("$.amount")).isEqualByComparingTo("12");
    shop.owner().api().put("/admin/ironing-rates/" + pajama, "rate", 8, "reason", "Eid").ok();
    ironed(shop, babu, "Pajama", 1);
    assertThat(babu.api().get("/shop/my-count/day").ok().<List<Number>>read("$[*].amount").stream().map(Number::intValue)).containsExactlyInAnyOrder(6, 6, 8);
    var seen = shop.accounts().api().get("/shop/ironing").ok();
    assertThat(seen.<List<Number>>read("$[?(@.ironerId=='" + babu.id() + "')].amount").get(0).doubleValue()).isEqualTo(20);
    assertThat(shop.accounts().api().get("/admin/ironing-rates").ok().<List<Object>>read("$[?(@.clothing=='Pajama')].before[*]")).hasSize(3);
  }

  /** Two ironers shared the work, and the wrong one has it in the list. */
  @Test
  void aWrongEntryIsStruckOutAndEnteredAgain() {
    var shop = shop();
    var shafiq = staff(UserRole.ironer);
    var babu = staff(UserRole.ironer);
    ironed(shop, shafiq, "Shirt", 2);
    long entry = shop.packer().api().get("/shop/ironing/" + shafiq.id()).ok().<Integer>read("$[0].id");
    shafiq.api().post("/shop/ironing/checks/" + entry + "/correct", "ironerId", shafiq.id(), "reason", "Mine").refused(403);
    shop.packer().api().post("/shop/ironing/checks/" + entry + "/correct", "reason", "Mine").refused(400);
    shop.packer().api().post("/shop/ironing/checks/" + entry + "/correct", "ironerId", babu.id(), "reason", "Babu ironed this one").ok();
    shop.packer().api().post("/shop/ironing/checks/" + entry + "/correct", "ironerId", babu.id(), "reason", "Again").refused(400);
    assertThat(shafiq.api().get("/shop/my-count").ok().<Integer>read("$.pieces")).isEqualTo(1);
    assertThat(babu.api().get("/shop/my-count").ok().<Integer>read("$.pieces")).isEqualTo(1);
    assertThat(shafiq.api().get("/shop/my-count/day").ok().text()).contains("Babu ironed this one");
  }

  // ── In two parts, missing and found ──────────────────────────────────────────

  /** ST-09: the three go home, and the fourth one follows without a charge. */
  @Test
  void theFinishedPiecesComeFirstAndTheLateOneFollows() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.inTheShop(customer, shop.item(4, "Shirt", "Wash")); // 140 + 40
    shop.open(order, 4).ok();
    UUID part = shop.part(order, "laundry");
    String shirt = piece(shop, order, "Shirt");
    shop.operations().api().post("/orders/" + order + "/rest-later").refused(400); // nothing holds it up
    shop.stainExpert().api().post("/shop/pieces/" + photographed(shop, shirt) + "/question", "text", "Shall we try?").ok();
    shop.next(part, "sorted").ok();
    shop.next(part, "cleaning").ok();
    customer.api().post("/orders/" + order + "/rest-later").refused(400); // there is still time until the return day
    shop.operations().api().post("/orders/" + order + "/rest-later").ok();
    List<String> three = pieces(shop, order, "Shirt").stream().filter(id -> !id.equals(shirt)).toList();
    shop.packer().api().post("/shop/parts/" + part + "/check", "arrived", three, "ready", true).ok();
    assertThat(shop.seenByOffice(order).text("$.status")).isEqualTo("delivery_planned");
    shop.handOut(order, 145).ok(); // 105 for three shirts, and the delivery
    shop.handOver(order, 145, 145, null, null).ok();
    assertThat(shop.seenBy(customer, order).text("$.status")).isEqualTo("delivered");
    assertThat(customer.api().get("/notifications").ok().text()).contains("1 piece follows, this trip is free");
    assertThat(places(order)).containsExactlyInAnyOrder("3 with_customer", "1 waiting_for_customer");

    answer(customer, shop, order, true);
    shop.shiftLead().api().post("/shop/pieces/" + shirt + "/done", "from", "again_cleaning").ok();
    shop.packer().api().post("/shop/pieces/" + shirt + "/accept").ok();
    var rest = shop.seenBy(customer, order);
    assertThat(rest.text("$.status")).isEqualTo("ready");
    assertThat(rest.<Boolean>read("$.restNeedsTime")).isTrue();
    assertThat(shop.handOut(order, 35).refused(400).text()).contains("not chosen");
    customer.api().patch("/orders/" + order + "/reschedule", "delivery", Api.fields("day", Shop.day(12), "windowId", 2, "cost", 0)).ok();
    assertThat(shop.seenByOffice(order).text("$.status")).isEqualTo("delivery_planned");
    assertThat(shop.packer().api().get("/shop/parcels").ok().<List<Integer>>read("$[?(@.orderId=='" + order + "')].pieces")).containsExactly(1);
    shop.handOut(order, 35).ok();
    shop.handOver(order, 35, 35, null, null).ok();
    var end = shop.seenByOffice(order);
    assertThat(end.text("$.status")).isEqualTo("delivered");
    assertThat(end.money("$.money.due")).isEqualByComparingTo("0");
    assertThat(places(order)).containsExactly("4 with_customer");
  }

  /** Washer and ironer say it themselves, but only for what is on their list. */
  @Test
  void theWasherAndTheIronerReportAMissingPiece() {
    var shop = shop();
    var customer = customer();
    var washer = staff(UserRole.washer);
    UUID order = shop.inTheShop(customer, shop.item(3, "Shirt", "Wash+Iron"), shop.item(1, "Suit (coat and trousers)", "Dry Clean"));
    shop.open(order, 3, 1).ok();
    UUID part = shop.part(order, "laundry");
    String suit = piece(shop, order, "Suit (coat and trousers)");
    washer.api().post("/shop/pieces/" + suit + "/missing").refused(404); // dry cleaning
    String first = piece(shop, order, "Shirt");
    shop.ironer().api().post("/shop/pieces/" + first + "/missing").refused(404); // not ironed yet
    washer.api().post("/shop/pieces/" + first + "/missing").ok();
    washer.api().post("/shop/pieces/" + first + "/missing").refused(400); // a second tap
    assertThat(db.queryForObject("select mark::text from pieces where id = ?::uuid", String.class, first)).isEqualTo("missing");
    for (var reader : List.of(shop.shiftLead(), shop.operations())) {
      assertThat(reader.api().get("/notifications").ok().text()).contains("Reported by " + washer.name() + ". Please look for it.");
    }
    assertThat(customer.api().get("/notifications").ok().text()).contains("We are looking for a piece");
    washer.api().post("/shop/pieces/" + first + "/found").refused(403); // it goes to the packer or the shift lead
    shop.shiftLead().api().post("/shop/pieces/" + first + "/found").ok();

    shop.next(part, "sorted").ok();
    shop.next(part, "cleaning").ok();
    washer.api().post("/shop/pieces/" + first + "/missing").refused(404); // it is with the ironer now
    staff(UserRole.ironer).api().post("/shop/pieces/" + first + "/missing").refused(404); // another ironer
    shop.ironer().api().post("/shop/pieces/" + first + "/missing").ok();
    assertThat(db.queryForObject("select mark::text from pieces where id = ?::uuid", String.class, first)).isEqualTo("missing");
    shop.ironer().api().post("/shop/parts/" + part + "/ironed").ok(); // the others go on
  }

  @Test
  void aMissingShirtThatIsFoundAfterTheDeliveryFollows() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.inTheShop(customer, shop.item(2, "Shirt", "Iron"));
    shop.open(order, 2).ok();
    UUID part = shop.part(order, "laundry");
    shop.next(part, "sorted").ok();
    String shirt = piece(shop, order, "Shirt");
    shop.packer().api().post("/shop/pieces/" + shirt + "/missing").ok();
    assertThat(shop.owner().api().get("/shop/places").ok().<List<String>>read("$.places[?(@.place=='missing')].orders[?(@.id=='" + order + "')].what")).containsExactly("Shirt");
    shop.next(part, "ironing").ok();
    shop.ready(part).ok();
    shop.handOut(order, 60).ok();
    shop.handOver(order, 60, 60, null, null).ok();
    shop.packer().api().post("/shop/pieces/" + shirt + "/found").ok();
    assertThat(shop.seenByOffice(order).text("$.status")).isEqualTo("delivered");
    assertThat(places(order)).containsExactlyInAnyOrder("1 with_customer", "1 ironing"); // it was missed at the ironer's
    shop.ironer().api().post("/shop/pieces/" + shirt + "/done", "from", "again_ironing").ok();
    shop.packer().api().post("/shop/pieces/" + shirt + "/accept").ok();
    assertThat(shop.seenByOffice(order).text("$.status")).isEqualTo("ready");
  }

  /** The suit takes longer. The washing does not wait for it. */
  @Test
  void aWholePartCanFollow() {
    var shop = shop();
    var customer = customer();
    UUID order = shop.inTheShop(customer, shop.item(1, "Suit (coat and trousers)", "Dry Clean"), shop.item(2, "Shirt", "Wash"));
    shop.open(order, 1, 2).ok();
    UUID shirts = shop.part(order, "laundry");
    shop.next(shirts, "sorted").ok();
    shop.next(shirts, "cleaning").ok();
    shop.ready(shirts).ok();
    shop.next(shop.part(order, "dry_cleaning"), "sorted").ok();
    db.update("update stops set day = current_date where order_id = ? and kind = 'delivery'", order);
    assertThat(shop.seenBy(customer, order).<Boolean>read("$.canComeInTwo")).isTrue();
    customer.api().post("/orders/" + order + "/rest-later").ok();
    assertThat(shop.seenByOffice(order).text("$.status")).isEqualTo("delivery_planned");
    assertThat(places(order)).containsExactlyInAnyOrder("2 packed", "1 cleaning");
    assertThat(shop.seenByOffice(order).money("$.money.dueNow")).isEqualByComparingTo("70"); // the suit is paid when it comes

    // It is ready before the parcel leaves, so it goes with the others
    String suit = shop.stainExpert().api().get("/shop/single-pieces").ok().<List<String>>read("$[?(@.order.orderId=='" + order + "')].piece.id").get(0);
    staff(UserRole.washer).api().post("/shop/pieces/" + suit + "/done", "from", "again_cleaning").refused(404); // dry cleaning
    shop.shiftLead().api().post("/shop/pieces/" + suit + "/done", "from", "again_cleaning", "ironerId", shop.ironer().id()).ok();
    shop.shiftLead().api().post("/shop/pieces/" + suit + "/done", "from", "again_ironing").ok();
    shop.packer().api().post("/shop/pieces/" + suit + "/accept").ok();
    assertThat(shop.packer().api().get("/shop/parcels").ok().<List<Integer>>read("$[?(@.orderId=='" + order + "')].pieces")).containsExactly(3);
    shop.handOut(order, 470).ok();
  }

  /** OW-02: all places together are all pieces that were collected and are not yet returned. */
  @Test
  void theOwnerSeesWhereEveryPieceIs() {
    var shop = shop();
    UUID order = shop.inTheShop(customer(), shop.item(3, "Shirt", "Iron"));
    shop.open(order, 3).ok();
    shop.next(shop.part(order, "laundry"), "sorted").ok();
    for (Person person : List.of(shop.owner(), shop.operations(), shop.shiftLead())) {
      var seen = person.api().get("/shop/places").ok();
      List<Integer> all = seen.read("$.places[*].pieces");
      assertThat(all.stream().mapToInt(Integer::intValue).sum()).isEqualTo(seen.<Integer>read("$.total"));
      assertThat(seen.<List<Integer>>read("$.places[?(@.place=='ironing' && @.personId=='" + shop.ironer().id() + "')].orders[?(@.id=='" + order + "')].pieces")).containsExactly(3);
    }
  }

  // ── Small steps ──────────────────────────────────────────────────────────────

  /** Booked, ironed by this one and accepted. */
  private void ironed(Shop shop, Person ironer, String clothing, int pieces) {
    UUID order = shop.inTheShop(customer(), shop.item(pieces, clothing, "Iron"));
    shop.open(order, pieces).ok();
    UUID part = shop.part(order, "laundry");
    shop.shiftLead().api().post("/shop/parts/" + part + "/next", "from", "sorted", "ironerId", ironer.id()).ok();
    ironer.api().post("/shop/parts/" + part + "/ironed").ok();
    shop.ready(part).ok();
  }

  private String refusedBy(String sql, Object... values) {
    try {
      db.update(sql, values);
      return "";
    } catch (DataAccessException ex) {
      return ex.getMessage();
    }
  }

  private static Answer answer(Person who, Shop shop, UUID order, boolean yes) {
    String question = shop.seenByOffice(order).text("$.pieceNotes[0].question.id");
    return who.api().post("/orders/" + order + "/questions/" + question + "/answer", "yes", yes).ok();
  }

  /** The packer's first tap is saved at once, and "Ready" can be taken back for a moment, as the ironer can take back "done". */
  @Test
  void aWrongReadyIsTakenBackUntilTheParcelLeaves() {
    var shop = shop();
    var shafiq = staff(UserRole.ironer);
    UUID order = shop.inTheShop(customer(), shop.item(2, "Jacket", "Iron"));
    shop.open(order, 2).ok();
    UUID part = shop.part(order, "laundry");
    shop.shiftLead().api().post("/shop/parts/" + part + "/next", "from", "sorted", "ironerId", shafiq.id()).ok();
    shafiq.api().post("/shop/parts/" + part + "/ironed").ok();
    List<String> jackets = pieces(shop, order, "Jacket");
    var harun = shop.packer().api();
    harun.post("/shop/parts/" + part + "/here", "arrived", List.of(jackets.get(0)), "ready", false).ok();
    shafiq.api().post("/shop/parts/" + part + "/ironed/undo").refused(400); // the packer holds it already
    harun.post("/shop/parts/" + part + "/here", "arrived", List.of(jackets.get(1)), "ready", false).ok();
    assertThat(harun.get("/shop/checks").ok().<List<Boolean>>read("$[?(@.orderId=='" + order + "')].parts[*].lines[*].pieces[*].arrived")).containsExactly(true, true);
    harun.post("/shop/parts/" + part + "/ready/undo").refused(400); // not ready yet

    shop.ready(part).ok();
    assertThat(shafiq.api().get("/shop/my-count").ok().<Integer>read("$.pieces")).isEqualTo(2);
    assertThat(harun.get("/shop/checks/just-done").ok().<List<String>>read("$[*].partId")).contains(part.toString());
    assertThat(staff(UserRole.packer).api().get("/shop/checks/just-done").ok().<List<String>>read("$[*].partId")).doesNotContain(part.toString());
    staff(UserRole.packer).api().post("/shop/parts/" + part + "/ready/undo").refused(400); // not his tap
    harun.post("/shop/parts/" + part + "/ready/undo").ok();
    assertThat(shop.seenByOffice(order).text("$.status")).isEqualTo("final_check");
    assertThat(shafiq.api().get("/shop/my-count").ok().<Integer>read("$.pieces")).isZero();
    assertThat(harun.get("/shop/checks").ok().<List<String>>read("$[*].orderId")).contains(order.toString());
    assertThat(shop.operations().api().get("/notifications").ok().text()).contains("Not ready yet");
    harun.post("/shop/parts/" + part + "/ready/undo").refused(400); // once is enough

    shop.ready(part).ok();
    assertThat(shafiq.api().get("/shop/my-count").ok().<Integer>read("$.pieces")).isEqualTo(2); // counted once, not twice
    assertThat(shop.seenByOffice(order).text("$.status")).isEqualTo("delivery_planned");
    Number due = shop.packer().api().get("/shop/parcels").ok().<List<Number>>read("$[?(@.orderId=='" + order + "')].due").get(0);
    shop.handOut(order, due).ok();
    harun.post("/shop/parts/" + part + "/ready/undo").refused(400); // the parcel has left
    assertThat(harun.get("/shop/checks/just-done").ok().<List<String>>read("$[*].partId")).doesNotContain(part.toString());
  }

  @Test
  void aWrongReadyCanBeTakenBackOnlyForTenMinutes() {
    var shop = shop();
    UUID order = shop.inTheShop(customer(), shop.item(1, "Shirt", "Iron"));
    shop.open(order, 1).ok();
    shop.pack(order);
    UUID part = shop.part(order, "laundry");
    db.update("update order_parts set step_since = now() - interval '11 minutes' where id = ?", part);
    shop.packer().api().post("/shop/parts/" + part + "/ready/undo").refused(400);
    assertThat(shop.packer().api().get("/shop/checks/just-done").ok().<List<String>>read("$[*].partId")).doesNotContain(part.toString());
  }

  private static List<String> pieces(Shop shop, UUID order, String clothing) {
    return shop.shiftLead().api().get("/shop/board").ok().read("$.orders[?(@.orderId=='" + order + "')].parts[*].lines[?(@.clothing=='" + clothing + "')].pieces[*].id");
  }

  private static String piece(Shop shop, UUID order, String clothing) {
    return pieces(shop, order, clothing).get(0);
  }

  private static String onBoard(Shop shop, UUID order, String clothing, String what) {
    List<Object> found = shop.shiftLead().api().get("/shop/board").ok()
        .read("$.orders[?(@.orderId=='" + order + "')].parts[*].lines[?(@.clothing=='" + clothing + "')].pieces[*]." + what);
    return String.valueOf(found.get(0));
  }

  private List<String> places(UUID order) {
    return db.queryForList("select count(*) || ' ' || place from piece_places where order_id = ? group by place", String.class, order);
  }

  /** @return the same piece */
  private static String photographed(Shop shop, String piece) {
    shop.stainExpert().api().upload("/shop/pieces/" + piece + "/photos", photo("jpg"), Instant.now()).ok();
    return piece;
  }

  private static byte[] photo(String type) {
    try {
      var file = new ByteArrayOutputStream();
      ImageIO.write(new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB), type, file);
      return file.toByteArray();
    } catch (IOException ex) {
      throw new IllegalStateException(ex);
    }
  }
}
