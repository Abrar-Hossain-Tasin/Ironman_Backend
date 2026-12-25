package com.ironman.service;

import com.ironman.config.BadRequestException;
import java.util.regex.Pattern;

/** Mobile numbers of Bangladesh in the one spelling of the database: +8801XXXXXXXXX. */
public final class PhoneNumbers {
  private static final Pattern MOBILE = Pattern.compile("(?:(?:\\+|00)?880|0)?(1[3-9]\\d{8})");

  private PhoneNumbers() {
  }

  /** Understands 017…, 88017…, +88017…, spaces, hyphens and Bangla digits. Gives null, if it is no such number. */
  public static String clean(String typed) {
    var mobile = MOBILE.matcher(plainDigits(typed));
    return mobile.matches() ? "+880" + mobile.group(1) : null;
  }

  public static String required(String typed) {
    String phone = clean(typed);
    if (phone == null) {
      throw new BadRequestException("This is not a mobile number of Bangladesh. Example: 01712 345678");
    }
    return phone;
  }

  /** "01712345678", as people write it. */
  public static String local(String phone) {
    return phone != null && phone.startsWith("+880") ? "0" + phone.substring(4) : phone;
  }

  /** Bangla digits become 0 to 9. Spaces, hyphens, brackets and invisible signs from copying go away. */
  public static String plainDigits(String typed) {
    var plain = new StringBuilder();
    for (char sign : (typed == null ? "" : typed).toCharArray()) {
      int digit = Character.digit(sign, 10);
      boolean ignored = Character.isWhitespace(sign) || Character.isSpaceChar(sign)
          || Character.getType(sign) == Character.FORMAT || "-().".indexOf(sign) >= 0;
      if (digit >= 0) {
        plain.append(digit);
      } else if (!ignored) {
        plain.append(sign);
      }
    }
    return plain.toString();
  }
}
