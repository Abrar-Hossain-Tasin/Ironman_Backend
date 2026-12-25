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
      Md. Karim booked for BDT 450. Pickup Mon 5 Jan, 10:00-12:00. | Md. Karim বুক করেছেন, 450 টাকা। কাপড় নেওয়া: সোম 5 জানুয়ারি, সকাল 10টা – দুপুর 12টা।
      Karim booked by phone with Farzana for BDT 450. | Karim ফোনে বুক করেছেন, 450 টাকা। লিখেছেন Farzana।
      BDT 95.5 less than on your name (BDT 1200). | আপনার নামে ছিল 1200 টাকা, তার চেয়ে 95.5 টাকা কম।
      The button was already loose. | The button was already loose.
      """)
  void aMessageInBangla(String english, String inBangla) {
    assertThat(bangla.in("bn", english)).isEqualTo(inBangla);
    assertThat(bangla.in("en", english)).isEqualTo(english);
  }

  @Test
  void clothesHaveTheirNameFromThePriceList() {
    String shirt = db.queryForObject("select name from clothing_types where name = 'Shirt'", String.class);
    String shirtBn = db.queryForObject("select name_bn from clothing_types where name = 'Shirt'", String.class);
    String work = db.queryForObject("select name from service_categories order by name limit 1", String.class);
    String workBn = db.queryForObject("select name_bn from service_categories order by name limit 1", String.class);
    assertThat(bangla.in("bn", shirt + ", " + work + ", tag 12: She says a button is loose.")).isEqualTo(shirtBn + ", " + workBn + ", ট্যাগ 12: She says a button is loose.");
    assertThat(bangla.in("bn", "Return: Sat 7 Mar, 18:00-20:00, Jashim.\n2 pieces, BDT 90."))
        .isEqualTo("ফেরত: শনি 7 মার্চ, সন্ধ্যা 6টা – রাত 8টা, Jashim।\n2টি কাপড়, 90 টাকা।");
  }

  @Test
  void anAreaHasItsBanglaNameEvenWithACommaInIt() {
    db.update("insert into areas (name, name_bn, display_order) values ('Lake City, Block A to D', 'লেক সিটি, ব্লক এ থেকে ডি', 90)");
    assertThat(bangla.in("bn", "Pickup IRM-20260307-0001, Sat 7 Mar, 18:00-20:00, Lake City, Block A to D"))
        .isEqualTo("কাপড় নেওয়া IRM-20260307-0001, শনি 7 মার্চ, সন্ধ্যা 6টা – রাত 8টা, লেক সিটি, ব্লক এ থেকে ডি");
  }
}
