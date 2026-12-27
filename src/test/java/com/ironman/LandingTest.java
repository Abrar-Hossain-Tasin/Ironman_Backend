package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.config.ShopTime;
import com.ironman.service.NightlyCleanup;
import com.ironman.support.Api;
import com.ironman.support.Api.Answer;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** What stands at the top of the landing page, and what opens as soon as somebody comes in. No other test looks at it. */
class LandingTest extends ApiTest {
  private static final LocalDate TODAY = ShopTime.today();

  @Autowired
  private NightlyCleanup nightlyCleanup;

  /** The three slides that the shop begins with, and no announcement. Only they have an English title. */
  @AfterEach
  void asAtTheBeginning() {
    db.update("update landing_page set hero_moves = true, hero_shown = true");
    db.update("update hero_slides set is_active = title is not null, display_order = case when title is null then 9 else position(drawing in 'iron van machine') end");
    db.update("update announcements set is_active = false");
  }

  @Test
  void whoeverComesInSeesTheSlidesWithoutSigningIn() {
    var page = visitor().get("/services/landing").ok();
    assertThat(page.<List<String>>read("$.slides[*].title")).containsExactly("Professional laundry care,", "No time for laundry?", "From everyday shirts");
    assertThat(page.text("$.slides[0].titleBn")).isEqualTo("পেশাদার লন্ড্রি সেবা,");
    assertThat(page.text("$.slides[0].titleEndBn")).isEqualTo("আপনার দোরগোড়ায়");
    assertThat(page.<List<String>>read("$.slides[*].drawing")).containsExactly("iron", "van", "machine");
    assertThat(page.<List<Object>>read("$.announcements")).isEmpty();
  }

  @Test
  void theOfficeStopsTheMovingAndChangesTheOrder() {
    var office = shop().operations().api();
    var before = office.get("/admin/landing").ok();
    assertThat(before.<Boolean>read("$.heroMoves")).isTrue();
    List<String> slides = before.read("$.slides[?(@.active==true)].id");
    var turned = new ArrayList<>(slides);
    Collections.reverse(turned);

    var after = office.put("/admin/landing/hero", "moves", false, "slides", turned).ok();
    assertThat(after.<Boolean>read("$.heroMoves")).isFalse();
    assertThat(after.<List<String>>read("$.slides[?(@.active==true)].id")).isEqualTo(turned);
    assertThat(after.text("$.slides[0].changedBy")).isEqualTo(shop().operations().name());
    assertThat(shownSlides()).containsExactly(turned.get(0));

    office.put("/admin/landing/hero", "moves", true, "slides", slides).ok();
    assertThat(shownSlides()).isEqualTo(slides);
  }

  /** The slides wait, and nothing else on the page changes. A page from before does not know the switch, and leaves it as it is. */
  @Test
  void theOfficeSwitchesTheTopOfThePageOffAndOn() {
    var office = shop().operations().api();
    List<String> slides = office.get("/admin/landing").ok().read("$.slides[?(@.active==true)].id");
    assertThat(visitor().get("/services/landing").ok().<Boolean>read("$.heroShown")).isTrue();
    var off = office.put("/admin/landing/hero", "shown", false, "moves", true, "slides", slides).ok();
    assertThat(off.<Boolean>read("$.heroShown")).isFalse();
    assertThat(off.<List<Object>>read("$.slides[?(@.active==true)]")).hasSameSizeAs(slides);
    add(office, "titleBn", "শুক্রবার বন্ধ");
    var page = visitor().get("/services/landing").ok();
    assertThat(page.<Boolean>read("$.heroShown")).isFalse();
    assertThat(page.<List<Object>>read("$.slides")).isEmpty();
    assertThat(page.<List<Object>>read("$.announcements")).hasSize(1);
    office.put("/admin/landing/hero", "moves", true, "slides", slides).ok();
    assertThat(shownSlides()).isEmpty();
    office.put("/admin/landing/hero", "shown", true, "moves", true, "slides", slides).ok();
    assertThat(shownSlides()).isEqualTo(slides);
  }

  /** The words are in the picture. So nothing of it is cut off, and nobody has to write them again. */
  @Test
  void aDesignOfTheShopNeedsNoWords() {
    var office = shop().operations().api();
    String design = office.upload("/admin/landing/pictures", photo("png"), Instant.now()).ok().text("$.id");
    assertThat(office.post("/admin/landing/slides", slide("titleBn", " ", "pictureId", design)).refused(400).text()).contains("Please write a title in Bangla.");
    assertThat(office.post("/admin/landing/slides", slide("titleBn", null, "wholePicture", true)).refused(400).text()).contains("Please choose the picture of your design first.");
    office.post("/admin/landing/slides", slide("titleBn", null, "pictureId", design, "wholePicture", true)).ok();
    var slide = visitor().get("/services/landing").ok().<List<Map<String, Object>>>read("$.slides[?(@.pictureId=='" + design + "')]").get(0);
    assertThat(slide).containsEntry("titleBn", null).containsEntry("wholePicture", true);

    office.post("/admin/landing/announcements", announcement("titleBn", null, "pictureId", design)).refused(400);
    office.post("/admin/landing/announcements", announcement("titleBn", null, "wholePicture", true)).refused(400);
    assertThat(office.post("/admin/landing/announcements", announcement("onPage", true)).refused(400).text()).contains("Only a picture can stand on the landing page.");
    String sale = add(office, "kind", "sale", "titleBn", null, "pictureId", design, "wholePicture", true, "onPage", true);
    var news = visitor().get("/services/landing").ok().<List<Map<String, Object>>>read("$.announcements[?(@.id=='" + sale + "')]").get(0);
    assertThat(news).containsEntry("titleBn", null).containsEntry("wholePicture", true).containsEntry("onPage", true)
        .containsEntry("pictureWidth", 400).containsEntry("pictureHeight", 300); // the page keeps its place free
  }

  @Test
  void aSlideWithAPictureThatEverybodyMaySee() throws IOException {
    var office = shop().accounts().api();
    String picture = office.upload("/admin/landing/pictures", photo("png"), Instant.now()).ok().text("$.id");
    var saved = office.post("/admin/landing/slides", slide("titleBn", " ঈদের কাপড় ", "title", " ", "pictureId", picture)).ok();
    String id = saved.<List<String>>read("$.slides[?(@.titleBn=='ঈদের কাপড়')].id").get(0);
    var shown = visitor().get("/services/landing").ok().<List<Map<String, Object>>>read("$.slides[?(@.id=='" + id + "')]").get(0);
    assertThat(shown).containsEntry("title", null).containsEntry("pictureId", picture);

    var file = visitor().get("/services/landing/pictures/" + picture).ok();
    assertThat(file.headers().firstValue("Content-Type")).contains("image/jpeg");
    assertThat(file.headers().firstValue("Cache-Control").orElseThrow()).contains("max-age=31536000", "public", "immutable");
    assertThat(ImageIO.read(new ByteArrayInputStream(file.body())).getWidth()).isEqualTo(400);

    office.put("/admin/landing/slides/" + id, slide("titleBn", "ঈদের কাপড়", "pictureId", picture, "active", false)).ok();
    assertThat(shownSlides()).doesNotContain(id);
  }

  @Test
  void notMoreSlidesThanAnybodyWaitsFor() {
    var office = shop().owner().api();
    for (int i = 4; i <= 6; i++) {
      office.post("/admin/landing/slides", slide("titleBn", "স্লাইড " + i)).ok();
    }
    assertThat(shownSlides()).hasSize(6);
    assertThat(office.post("/admin/landing/slides", slide("titleBn", "স্লাইড 7")).refused(400).text()).contains("Six slides are on already");
    office.post("/admin/landing/slides", slide("titleBn", "স্লাইড 7", "active", false)).ok();
    assertThat(shownSlides()).hasSize(6);
  }

  @Test
  void anAnnouncementRunsOnItsDays() {
    var office = shop().operations().api();
    String today = add(office, "titleBn", "আজ শুরু", "firstDay", TODAY, "lastDay", TODAY);
    String always = add(office, "titleBn", "শেষ নেই", "firstDay", TODAY.minusDays(9), "opens", false);
    String tomorrow = add(office, "titleBn", "কাল শুরু", "firstDay", TODAY.plusDays(1), "lastDay", TODAY.plusDays(2));
    String off = add(office, "titleBn", "বন্ধ", "active", false);
    String over = add(office, "titleBn", "শেষ", "firstDay", TODAY.minusDays(1), "lastDay", TODAY);
    db.update("update announcements set last_day = ? where id = ?::uuid", TODAY.minusDays(1), over);

    var page = visitor().get("/services/landing").ok();
    assertThat(page.<List<String>>read("$.announcements[*].id")).containsExactly(always, today); // the newest first
    assertThat(page.<List<Boolean>>read("$.announcements[*].opens")).containsExactly(false, true);
    assertThat(page.text("$.announcements[1].lastDay")).isEqualTo(TODAY.toString());

    var list = office.get("/admin/landing").ok();
    assertThat(list.<List<String>>read("$.announcements[?(@.id in ['" + String.join("','", today, always, tomorrow, off, over) + "'])].state"))
        .containsExactly("running", "running", "coming", "off", "over");
    assertThat(list.text("$.announcements[0].changedBy")).isEqualTo(shop().operations().name());

    assertThat(office.put("/admin/landing/announcements/" + over, announcement("firstDay", TODAY.minusDays(3), "lastDay", TODAY.minusDays(1))).refused(400).text())
        .contains("The last day is over already");
    office.post("/admin/landing/announcements", announcement("firstDay", TODAY.plusDays(3), "lastDay", TODAY.plusDays(2))).refused(400);
  }

  /** Whoever has closed it sees it again only after a change. */
  @Test
  void aChangeIsSeen() {
    var office = shop().operations().api();
    String id = add(office, "titleBn", "শুক্রবার বন্ধ");
    String first = visitor().get("/services/landing").ok().text("$.announcements[0].changedAt");
    assertThat(visitor().get("/services/landing").ok().text("$.announcements[0].changedAt")).isEqualTo(first);
    office.put("/admin/landing/announcements/" + id, announcement("titleBn", "শনিবার বন্ধ")).ok();
    assertThat(Instant.parse(visitor().get("/services/landing").ok().text("$.announcements[0].changedAt"))).isAfter(Instant.parse(first));
  }

  @Test
  void aSaleShowsItsCouponOnlyWhileItCanBeUsed() {
    var owner = shop().owner().api();
    String known = coupon(owner, "EIDSALE", "description", "20% off before Eid");
    String secret = coupon(owner, "ONLYFORRAFI");
    String later = coupon(owner, "NEXTWEEK", "description", "Next week", "validFrom", Instant.now().plusSeconds(86_400));
    var office = shop().operations().api();
    assertThat(office.get("/admin/landing").ok().<List<String>>read("$.coupons[*].code")).contains("EIDSALE", "NEXTWEEK").doesNotContain("ONLYFORRAFI");

    String sale = add(office, "kind", "sale", "titleBn", "ঈদের ছাড়", "couponId", known);
    assertThat(visitor().get("/services/landing").ok().text("$.announcements[0].couponCode")).isEqualTo("EIDSALE");
    assertThat(office.post("/admin/landing/announcements", announcement("couponId", secret)).refused(400).text()).contains("cannot use this coupon");
    office.put("/admin/landing/announcements/" + sale, announcement("kind", "sale", "couponId", later)).ok();
    assertThat(visitor().get("/services/landing").ok().text("$.announcements[0].couponCode")).isNull();

    // The coupon is switched off: the sale stays, without a code that would be refused, and it can still be changed
    office.put("/admin/landing/announcements/" + sale, announcement("kind", "sale", "couponId", known)).ok();
    owner.delete("/admin/coupons/" + known).ok();
    assertThat(visitor().get("/services/landing").ok().text("$.announcements[0].couponCode")).isNull();
    office.put("/admin/landing/announcements/" + sale, announcement("kind", "sale", "couponId", known, "active", false)).ok();
    assertThat(visitor().get("/services/landing").ok().<List<Object>>read("$.announcements")).isEmpty();
  }

  @Test
  void onlyPicturesAndOnlyWhatIsUsed() {
    var office = shop().operations().api();
    office.upload("/admin/landing/pictures", "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8), Instant.now()).refused(400);
    office.upload("/admin/landing/pictures", photo("gif"), Instant.now()).refused(400);
    visitor().get("/services/landing/pictures/" + UUID.randomUUID()).refused(404);
    office.post("/admin/landing/slides", slide("pictureId", UUID.randomUUID())).refused(400);

    String used = office.upload("/admin/landing/pictures", photo("jpg"), Instant.now()).ok().text("$.id");
    String forgotten = office.upload("/admin/landing/pictures", photo("jpg"), Instant.now()).ok().text("$.id");
    add(office, "pictureId", used, "active", false);
    db.update("update landing_pictures set added_at = now() - interval '2 days' where id in (?::uuid, ?::uuid)", used, forgotten);
    String justNow = office.upload("/admin/landing/pictures", photo("jpg"), Instant.now()).ok().text("$.id");
    nightlyCleanup.run();
    visitor().get("/services/landing/pictures/" + used).ok();
    visitor().get("/services/landing/pictures/" + justNow).ok();
    visitor().get("/services/landing/pictures/" + forgotten).refused(404);
  }

  private List<String> shownSlides() {
    return visitor().get("/services/landing").ok().read("$.slides[*].id");
  }

  /** The id of a new announcement. */
  private static String add(Api office, Object... fields) {
    Answer before = office.get("/admin/landing").ok();
    List<String> known = before.read("$.announcements[*].id");
    List<String> now = office.post("/admin/landing/announcements", announcement(fields)).ok().read("$.announcements[*].id");
    return now.stream().filter(id -> !known.contains(id)).findFirst().orElseThrow();
  }

  private static String coupon(Api owner, String code, Object... more) {
    var fields = Api.fields("code", code, "discountType", "percent", "discountValue", 20, "minOrderAmount", 0, "active", true);
    fields.putAll(Api.fields(more));
    return owner.post("/admin/coupons", fields).ok().text("$.id");
  }

  private static Map<String, Object> slide(Object... other) {
    var fields = Api.fields("titleBn", "নতুন", "drawing", "iron", "wholePicture", false, "active", true);
    fields.putAll(Api.fields(other));
    return fields;
  }

  private static Map<String, Object> announcement(Object... other) {
    var fields = Api.fields("kind", "notice", "titleBn", "খবর", "wholePicture", false, "opens", true, "onPage", false, "firstDay", TODAY, "active", true);
    fields.putAll(Api.fields(other));
    return fields;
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
