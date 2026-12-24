package com.ironman.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class PhoneNumbersTest {

  @ParameterizedTest
  @ValueSource(strings = {"01712345678", "1712345678", "8801712345678", "+8801712345678", "008801712345678", "+880 1712-345678",
      "(017) 1234 5678", " 01712.345678 ", "০১৭১২৩৪৫৬৭৮", "+৮৮০১৭১২৩৪৫৬৭৮", "\u202A+8801712345678\u202C"})
  void everySpellingIsTheSameNumber(String typed) {
    assertThat(PhoneNumbers.clean(typed)).isEqualTo("+8801712345678");
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"0171234567", "017123456789", "01212345678", "029871234", "+917123456789", "017123x5678", "nila@test.local"})
  void everythingElseIsNoNumber(String typed) {
    assertThat(PhoneNumbers.clean(typed)).isNull();
  }
}
