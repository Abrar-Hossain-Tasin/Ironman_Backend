package com.ironman.service;

import com.ironman.config.BrandingProperties;
import com.ironman.model.ShopIdentity;
import com.ironman.model.ShopLogo;
import com.ironman.repository.ShopIdentityRepository;
import com.ironman.repository.ShopLogoRepository;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** The name and the look of the shop for messages, e-mails and receipts: what the owner has written, or else the settings of the server. */
@Component
@RequiredArgsConstructor
public class Brand {
  private final BrandingProperties standard;
  private final ShopIdentityRepository identities;
  private final ShopLogoRepository logos;

  /** Of the website, the first one is where customers go. */
  @Value("${app.cors.allowed-origins:}")
  private String origins;

  public ShopIdentity identity() {
    return identities.findById(ShopIdentity.ONLY).orElseThrow(() -> new IllegalStateException("shop_identity is empty"));
  }

  /** In the language of the reader. */
  public String name(String language) {
    ShopIdentity own = identity();
    return first(in(language, own.getName(), own.getNameBn()), standard.getName());
  }

  /** In English, as every message is written. {@link Bangla} knows the Bangla name. */
  public String name() {
    return name("en");
  }

  public String tagline() {
    return first(in("en", identity().getTagline(), identity().getTaglineBn()), standard.getTagline());
  }

  public String address() {
    return first(in("en", identity().getAddress(), identity().getAddressBn()), standard.getCompanyAddress());
  }

  public String color() {
    return first(identity().getAccentColor(), standard.getThemeColor());
  }

  /** Of the server. An e-mail can show only a picture with an address of its own. */
  public String logoUrl() {
    return standard.getLogoUrl();
  }

  /** Where the links in messages go. Without an own setting it is the address that the website really has. */
  public String website() {
    return first(standard.getWebsite(), origins == null ? "" : origins.split(",")[0].trim());
  }

  /** For paper: ironman.com, and nothing while there is only a computer in the office. */
  public String websiteToRead() {
    String website = website();
    return website.startsWith("https://") ? website.substring("https://".length()) : null;
  }

  /** What the owner has uploaded. */
  @Transactional(readOnly = true)
  public Optional<byte[]> logo() {
    return Optional.ofNullable(identity().getLogoId()).flatMap(logos::findById).map(ShopLogo::getPng);
  }

  private static String in(String language, String english, String bangla) {
    return "bn".equals(language) ? first(bangla, english) : first(english, bangla);
  }

  private static String first(String one, String other) {
    return one == null || one.isBlank() ? other : one;
  }
}
