package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.service.Bangla;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;

/** Messages in the language of the person. */
class BanglaTest extends ApiTest {
  @Autowired
  private Bangla bangla;

  @ParameterizedTest
  @CsvSource(delimiter = '|', textBlock = """
      New order IR-1 | নতুন অর্ডার IR-1
      Md. Karim booked for BDT 450. Pickup Mon 5 Jan, 10 am – 12 pm. | Md. Karim বুক করেছেন, 450 টাকা। কাপড় সংগ্রহ: সোম 5 জানুয়ারি, সকাল 10টা – দুপুর 12টা।
      Karim booked by phone with Farzana for BDT 450. | Karim ফোনে বুক করেছেন, 450 টাকা। লিখেছেন Farzana।
      BDT 95.50 less than on your name (BDT 1,200). | আপনার নামে ছিল 1,200 টাকা, তার চেয়ে 95.50 টাকা কম।
      Return: Fri 6 Mar, 12:30 am – 9:15 am. | ফেরত: শুক্র 6 মার্চ, রাত 12:30 – সকাল 9:15।
      BDT 280 by bKash, not BDT 999,999. BDT 20 are still due. | বিকাশে 280 টাকা, 999,999 টাকা নয়। আরও 20 টাকা বকেয়া আছে।
      We did not receive BDT 140 in cash, so it does not count. | নগদে 140 টাকা আমরা পাইনি, তাই এটা ধরা হবে না।
      The button was already loose. | The button was already loose.
      Jashim tapped by mistake and is not on the way to you yet. Your time stays as it was: Sat 7 Mar, 6 pm – 8 pm. | Jashim ভুল করে চেপেছিলেন, এখনো আপনার কাছে রওনা দেননি। আপনার সময় আগের মতোই আছে: শনি 7 মার্চ, সন্ধ্যা 6টা – রাত 8টা।
      BDT 100 in cash, not BDT 140. Corrected by Rashed: The slip was wet | নগদে 100 টাকা, 140 টাকা নয়। ঠিক করেছেন Rashed: The slip was wet
      Other clothes in your order: IRM-1 | আপনার অর্ডারের কাপড় বদলানো হয়েছে: IRM-1
      We have counted again. 3 pieces are here, as we agreed. | আমরা আবার গুনেছি। 3টি কাপড়ই আছে, যেমন ঠিক হয়েছিল।
      4 pieces in bag B3 | 4টি কাপড়, ব্যাগ B3
      Karim booked for BDT 190. Pickup Mon 5 Jan, 10 am – 12 pm. It comes back on the same day. | Karim বুক করেছেন, 190 টাকা। কাপড় সংগ্রহ: সোম 5 জানুয়ারি, সকাল 10টা – দুপুর 12টা। কাপড় একই দিনে ফেরত যাবে।
      For the same day: IR-1 | একই দিনে ফেরত: IR-1
      Your clothes do not come back on the day of the pickup, so the extra price of BDT 50 is off. The total is now BDT 140. | কাপড় আর একই দিনে ফেরত যাচ্ছে না, তাই অতিরিক্ত চার্জ 50 টাকা বাদ দেওয়া হয়েছে। বর্তমান মোট 140 টাকা।
      The extra price is off: IR-1 | অতিরিক্ত চার্জ বাদ: IR-1
      That was our fault, so you do not pay the BDT 50 for it. The total is now BDT 140. You get BDT 50 back. | এটি আমাদের ত্রুটি, তাই এর অতিরিক্ত চার্জ 50 টাকা আপনাকে দিতে হবে না। বর্তমান মোট 140 টাকা। আপনি 50 টাকা ফেরত পাবেন।
      Shirt, Iron: The stain is old. A stronger cleaner can harm the cloth. Shall we try it? | শার্ট, ইস্ত্রি: দাগটি পুরোনো। বেশি কড়া রাসায়নিকে কাপড়ের ক্ষতি হতে পারে। চেষ্টা করব?
      Shirt, Iron: We do not clean this material. | শার্ট, ইস্ত্রি: আমরা এই ধরনের কাপড় পরিষ্কার করি না।
      In our call we agreed on 3, in the shop 2. | ফোনে ঠিক হয়েছিল 3টি, দোকানে পাওয়া গেছে 2টি।
      The extra price of BDT 50 is off. | অতিরিক্ত চার্জ 50 টাকা বাদ দেওয়া হয়েছে।
      BDT 50 too much was paid. It did not come back on the day of the pickup. | 50 টাকা বেশি দেওয়া হয়েছে। কাপড় একই দিনে ফেরত যায়নি।
      """)
  void aMessageInBangla(String english, String inBangla) {
    assertThat(bangla.in("bn", english)).isEqualTo(inBangla);
    assertThat(bangla.in("en", english)).isEqualTo(english);
  }

  /** A person's words stand in ~. They have to arrive as they were typed, and the rest has to be Bangla. */
  @ParameterizedTest
  @CsvSource(delimiter = '|', textBlock = """
      ~We pay BDT 150. Sorry for the work.~. You get BDT 150, and the work on this piece costs nothing. | We pay BDT 150. Sorry for the work. আপনি 150 টাকা পাবেন এবং এই কাপড়ের কাজের জন্য কোনো টাকা লাগবে না।
      BDT 100 in cash, not BDT 140. Corrected by Rashed: ~I took 2 pieces, 5 Jan, BDT 40~ | নগদে 100 টাকা, 140 টাকা নয়। ঠিক করেছেন Rashed: I took 2 pieces, 5 Jan, BDT 40
      We have written it down: ~I opened it at 4 pm.~. You get our answer in writing within 24 hours. | আপনার অভিযোগ নথিভুক্ত করা হয়েছে: I opened it at 4 pm. 24 ঘণ্টার মধ্যে আমাদের লিখিত উত্তর পাবেন।
      ~Is it 3 pieces?~ Please say yes or no on the page of the order, or call us. | Is it 3 pieces? অনুগ্রহ করে অর্ডারের পেজে হ্যাঁ বা না জানান, অথবা আমাদের ফোন করুন।
      Shirt, Iron: ~Please add a photo of the damage.~. Please answer on the page of the order, or call us. | শার্ট, ইস্ত্রি: অনুগ্রহ করে ক্ষতির একটি ছবি দিন। অনুগ্রহ করে অর্ডারের পাতায় উত্তর দিন, অথবা আমাদের ফোন করুন।
      Shirt, Iron: ~What did it cost, and how old is it?~ | শার্ট, ইস্ত্রি: এটির দাম কত ছিল, আর কতদিনের পুরোনো?
      Shirt, Iron: ~The stain is old. A stronger cleaner can harm the cloth. Shall we try it?~ | শার্ট, ইস্ত্রি: দাগটি পুরোনো। বেশি কড়া রাসায়নিকে কাপড়ের ক্ষতি হতে পারে। চেষ্টা করব?
      Nothing comes from the phone. It has no internet, it is off, or the app is closed. Since 5 Jan. | ফোন থেকে কিছু আসছে না। ইন্টারনেট নেই, ফোন বন্ধ, অথবা অ্যাপ বন্ধ। 5 জানুয়ারি থেকে।
      “Ready” was tapped by mistake. It is at the final check again. | “তৈরি” ভুলে চাপা হয়েছিল। এটা আবার চূড়ান্ত যাচাইয়ে আছে।
      Karim tapped by mistake. Please give it to the shop. Order IR-1. | Karim ভুলে চাপ দিয়েছিলেন। ব্যাগটা দোকানে জমা দিন। অর্ডার IR-1।
      Shirt, Iron, tag 61. It was sent back by mistake. | শার্ট, ইস্ত্রি, ট্যাগ 61। ভুলে ফেরত পাঠানো হয়েছিল।
      BDT 20 too much was paid. The shop pays for this piece, so the work costs nothing. | 20 টাকা বেশি দেওয়া হয়েছে। দোকান এই কাপড়ের ক্ষতিপূরণ দিচ্ছে, তাই কাজের জন্য কোনো টাকা লাগবে না।
      """)
  void whatAPersonHasTypedStaysAsItIs(String english, String inBangla) {
    String message = java.util.regex.Pattern.compile("~([^~]*)~").matcher(english).replaceAll(found -> Bangla.typed(found.group(1)));
    assertThat(bangla.in("bn", message)).isEqualTo(inBangla);
    assertThat(bangla.forCustomer("bn", message)).isEqualTo(inBangla);
    assertThat(bangla.in("en", message)).isEqualTo(english.replace(".~.", ".").replace("~", "")).isEqualTo(bangla.forCustomer("en", message));
  }

  /** A key of several sentences was never found, because a message was cut into sentences first. */
  @Test
  void everySentenceWithoutPlacesIsFound() throws Exception {
    var all = new tools.jackson.databind.ObjectMapper().readValue(new org.springframework.core.io.ClassPathResource("texts/messages.bn.json").getInputStream(),
        new tools.jackson.core.type.TypeReference<java.util.Map<String, String>>() {});
    all.forEach((english, inBangla) -> {
      assertThat(inBangla).as(english).doesNotContainPattern("[০-৯]"); // numbers are written 0 to 9 everywhere
      if (!english.contains("{")) {
        assertThat(bangla.in("bn", english)).isEqualTo(inBangla);
      }
    });
  }

  @Test
  void clothesHaveTheirNameFromThePriceList() {
    String shirt = db.queryForObject("select name from clothing_types where name = 'Shirt'", String.class);
    String shirtBn = db.queryForObject("select name_bn from clothing_types where name = 'Shirt'", String.class);
    String work = db.queryForObject("select name from service_categories order by name limit 1", String.class);
    String workBn = db.queryForObject("select name_bn from service_categories order by name limit 1", String.class);
    assertThat(bangla.in("bn", shirt + ", " + work + ", tag 12: She says a button is loose.")).isEqualTo(shirtBn + ", " + workBn + ", ট্যাগ 12: She says a button is loose.");
    assertThat(bangla.in("bn", "Return: Sat 7 Mar, 6 pm – 8 pm, Jashim.\n2 pieces, BDT 90."))
        .isEqualTo("ফেরত: শনি 7 মার্চ, সন্ধ্যা 6টা – রাত 8টা, Jashim।\n2টি কাপড়, 90 টাকা।");
  }

  @Test
  void anAreaHasItsBanglaNameEvenWithACommaInIt() {
    db.update("insert into areas (name, name_bn, display_order) values ('Lake City, Block A to D', 'লেক সিটি, ব্লক এ থেকে ডি', 90)");
    assertThat(bangla.in("bn", "Pickup IRM-20260307-0001, Sat 7 Mar, 6 pm – 8 pm, Lake City, Block A to D"))
        .isEqualTo("কাপড় সংগ্রহ IRM-20260307-0001, শনি 7 মার্চ, সন্ধ্যা 6টা – রাত 8টা, লেক সিটি, ব্লক এ থেকে ডি");
  }
}
