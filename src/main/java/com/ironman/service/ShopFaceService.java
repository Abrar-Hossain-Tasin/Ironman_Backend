package com.ironman.service;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.config.ShopTime;
import com.ironman.dto.identity.IdentityRequest;
import com.ironman.dto.identity.IdentityResponse;
import com.ironman.dto.identity.MessagesResponse;
import com.ironman.dto.identity.PolicyResponse;
import com.ironman.dto.identity.ShopResponse;
import com.ironman.dto.identity.TextRequest;
import com.ironman.dto.identity.TextsResponse;
import com.ironman.model.ListWord;
import com.ironman.model.MessageKind;
import com.ironman.model.ShopIdentity;
import com.ironman.model.ShopLogo;
import com.ironman.model.ShopText;
import com.ironman.repository.ShopIdentityRepository;
import com.ironman.repository.ShopLogoRepository;
import com.ironman.repository.ShopTextRepository;
import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** How the shop shows itself: name, logo and colours, the texts of the website, the policies and the words of the messages to customers. */
@Service
@RequiredArgsConstructor
public class ShopFaceService {
  private static final String SITE = "site.";
  private static final String POLICY = "policy.";
  private static final Pattern SITE_KEY = Pattern.compile("site\\.[a-zA-Z0-9.]{1,60}");
  private static final Pattern POLICY_KEY = Pattern.compile("policy\\.(terms|privacy|refund)");
  private static final Pattern PLACE = Pattern.compile("\\{\\d}");
  private static final int LONGEST_LINE = 600;
  private static final int VERSIONS_SHOWN = 30;
  /** White letters stand on both colours. With less nobody can read them, says the standard for everybody's eyes (WCAG AA). */
  private static final double READABLE = 4.5;

  /** One of the occasions in customer-messages.json. */
  private record Occasion(String name, MessageKind kind, List<Line> lines) {}

  /** Either a headline or a sentence. */
  private record Line(String title, String text, List<String> places) {
    String words() {
      return title == null ? text : title;
    }
  }

  private final ShopIdentityRepository identityRepository;
  private final ShopLogoRepository logoRepository;
  private final ShopTextRepository textRepository;
  private final ListService listService;
  private final PrincipalService principalService;
  private final HistoryService historyService;
  private final Brand brand;
  private final Bangla bangla;
  private final ObjectMapper json;

  // ── For everybody ────────────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public ShopResponse shop() {
    ShopIdentity own = brand.identity();
    var size = own.getLogoId() == null ? null : logoRepository.findSize(own.getLogoId());
    var texts = new LinkedHashMap<String, ShopResponse.Text>();
    textRepository.findNewest(SITE).stream().filter(text -> !text.isStandard())
        .forEach(text -> texts.put(text.getKey().substring(SITE.length()), new ShopResponse.Text(text.getEnglish(), text.getBangla(), text.isShown())));
    return new ShopResponse(own.getName(), own.getNameBn(), own.getTagline(), own.getTaglineBn(), own.getAddress(), own.getAddressBn(), own.getCity(), own.getCityBn(),
        own.getMainColor(), own.getAccentColor(), size == null ? null : new ShopResponse.Logo(own.getLogoId(), size.getWidth(), size.getHeight(), size.getClear()), texts,
        listService.of(ListWord.MARK).stream().map(word -> new ShopResponse.Word(word.getCode(), word.getName(), word.getNameBn(), word.isFixed(), word.isActive())).toList());
  }

  @Transactional(readOnly = true)
  public byte[] logo(UUID id) {
    return logoRepository.findById(id).orElseThrow(() -> new NotFoundException("This picture is not there any more.")).getPng();
  }

  /** @param name terms, privacy or refund */
  @Transactional(readOnly = true)
  public PolicyResponse policy(String name) {
    return textRepository.findTopByKeyOrderByIdDesc(POLICY + name).filter(text -> !text.isStandard())
        .map(text -> new PolicyResponse(text.getEnglish(), text.getBangla(), ShopTime.dayOf(text.getChangedAt()))).orElse(new PolicyResponse(null, null, null));
  }

  // ── Name and look ────────────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public IdentityResponse forTheOffice() {
    return new IdentityResponse(shop(), historyService.last(Set.of("identity"), Map.of()));
  }

  @Transactional
  public IdentityResponse saveIdentity(IdentityRequest request) {
    ShopIdentity shop = brand.identity();
    mustBeReadable(request.mainColor());
    mustBeReadable(request.accentColor());
    if (request.logoId() != null && !logoRepository.existsById(request.logoId())) {
      throw new BadRequestException("This picture is not there any more. Please choose it again.");
    }
    var before = valuesOf(shop);
    shop.setName(text(request.name()));
    shop.setNameBn(text(request.nameBn()));
    shop.setTagline(text(request.tagline()));
    shop.setTaglineBn(text(request.taglineBn()));
    shop.setAddress(text(request.address()));
    shop.setAddressBn(text(request.addressBn()));
    shop.setCity(text(request.city()));
    shop.setCityBn(text(request.cityBn()));
    shop.setMainColor(color(request.mainColor()));
    shop.setAccentColor(color(request.accentColor()));
    shop.setLogoId(request.logoId());
    var after = valuesOf(shop);
    if (before.equals(after)) {
      throw new BadRequestException("Nothing is different.");
    }
    shop.setUpdatedAt(Instant.now());
    identityRepository.saveAndFlush(shop);
    after.forEach((what, value) -> historyService.changedIfOther("identity", ShopIdentity.ONLY, what, before.get(what), value, request.reason()));
    return forTheOffice();
  }

  /** It is shown only after {@link #saveIdentity}. */
  @Transactional
  public ShopResponse.Logo addLogo(byte[] file) {
    var picture = PhotoFile.logo(file);
    var logo = logoRepository.saveAndFlush(new ShopLogo(picture.png(), picture.width(), picture.height(), picture.clear(), principalService.currentUser().getId()));
    return new ShopResponse.Logo(logo.getId(), logo.getWidth(), logo.getHeight(), logo.isClear());
  }

  private static Map<String, Object> valuesOf(ShopIdentity shop) {
    var values = new LinkedHashMap<String, Object>();
    values.put("name", shop.getName());
    values.put("name_bn", shop.getNameBn());
    values.put("tagline", shop.getTagline());
    values.put("tagline_bn", shop.getTaglineBn());
    values.put("address", shop.getAddress());
    values.put("address_bn", shop.getAddressBn());
    values.put("city", shop.getCity());
    values.put("city_bn", shop.getCityBn());
    values.put("main_color", shop.getMainColor());
    values.put("accent_color", shop.getAccentColor());
    values.put("logo", shop.getLogoId());
    return values;
  }

  private static void mustBeReadable(String color) {
    if (color != null && !color.isBlank() && 1.05 / (brightness(color) + 0.05) < READABLE) {
      throw new BadRequestException("White letters cannot be read on this colour. Please choose a darker one.");
    }
  }

  /** From 0 for black to 1 for white, as eyes see it. */
  private static double brightness(String color) {
    double[] part = new double[3];
    for (int i = 0; i < 3; i++) {
      double value = Integer.parseInt(color.substring(1 + 2 * i, 3 + 2 * i), 16) / 255.0;
      part[i] = value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }
    return 0.2126 * part[0] + 0.7152 * part[1] + 0.0722 * part[2];
  }

  // ── Texts ────────────────────────────────────────────────────────────────────

  /** @param beginning "site." or "policy." */
  @Transactional(readOnly = true)
  public TextsResponse texts(String beginning) {
    if (!Set.of(SITE, POLICY).contains(beginning)) {
      throw new NotFoundException("Text not found");
    }
    Function<ShopText, TextsResponse.Text> shown = text -> new TextsResponse.Text(text.getKey(), text.getEnglish(), text.getBangla(), text.isShown(), text.getChangedAt(),
        text.getChangedBy().getFullName(), text.getReason());
    return new TextsResponse(textRepository.findNewest(beginning).stream().map(shown).toList(),
        textRepository.findByKeyStartingWithOrderByIdDesc(beginning, Limit.of(VERSIONS_SHOWN)).stream().map(shown).toList());
  }

  /** Always a new row, so every older version stays. */
  @Transactional
  public void saveText(TextRequest request) {
    String key = request.key().trim();
    String english = text(request.english());
    String bn = text(request.bangla());
    boolean shown = !Boolean.FALSE.equals(request.shown());
    if (key.startsWith(Bangla.OWN_WORDS)) {
      checkMessage(key.substring(Bangla.OWN_WORDS.length()), english, bn);
      shown = true;
    } else if (SITE_KEY.matcher(key).matches()) {
      mustBeShort(english);
      mustBeShort(bn);
    } else if (POLICY_KEY.matcher(key).matches()) {
      shown = true;
    } else {
      throw new NotFoundException("Text not found");
    }
    var before = textRepository.findTopByKeyOrderByIdDesc(key);
    boolean isSame = before.map(old -> Objects.equals(old.getEnglish(), english) && Objects.equals(old.getBangla(), bn)).orElse(english == null && bn == null)
        && before.map(ShopText::isShown).orElse(true) == shown;
    if (isSame) {
      throw new BadRequestException("Nothing is different.");
    }
    textRepository.saveAndFlush(new ShopText(key, english, bn, shown, principalService.currentUser(), request.reason().trim()));
  }

  private static void mustBeShort(String text) {
    if (text != null && text.length() > LONGEST_LINE) {
      throw new BadRequestException("This text is too long. At most " + LONGEST_LINE + " letters fit.");
    }
  }

  // ── Messages to customers ────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public MessagesResponse messages() {
    Map<String, ShopText> own = textRepository.findNewest(Bangla.OWN_WORDS).stream().collect(Collectors.toMap(ShopText::getKey, Function.identity()));
    return new MessagesResponse(occasions().stream().map(occasion -> new MessagesResponse.Occasion(occasion.name(), occasion.kind().isSms(), occasion.lines().stream().map(line -> {
      ShopText written = own.get(Bangla.OWN_WORDS + line.words());
      return new MessagesResponse.Line(Bangla.OWN_WORDS + line.words(), line.title() != null, line.places() == null ? List.of() : line.places(), line.words(),
          bangla.standardOf(line.words()), written == null ? null : written.getEnglish(), written == null ? null : written.getBangla());
    }).toList())).toList());
  }

  private void checkMessage(String standard, String english, String bn) {
    if (occasions().stream().flatMap(occasion -> occasion.lines().stream()).noneMatch(line -> line.words().equals(standard))) {
      throw new NotFoundException("Text not found");
    }
    mustKeepPlaces(standard, english);
    mustKeepPlaces(bangla.standardOf(standard), bn);
  }

  /** The order number, the amount and so on. Without them, or with one that nobody fills, the customer would read nonsense. */
  private static void mustKeepPlaces(String standard, String own) {
    if (own == null) {
      return;
    }
    mustBeShort(own);
    if (own.contains("\n")) {
      throw new BadRequestException("A sentence of a message has only one line.");
    }
    if (!placesOf(standard).equals(placesOf(own)) || own.replaceAll("\\{\\d}", "").matches(".*[{}].*")) {
      throw new BadRequestException("Please keep everything that stands in { }. The system writes the order number, the amount and the like there.");
    }
  }

  private static Set<String> placesOf(String text) {
    return PLACE.matcher(text).results().map(found -> found.group()).collect(Collectors.toCollection(TreeSet::new));
  }

  private List<Occasion> occasions() {
    try (var file = new ClassPathResource("texts/customer-messages.json").getInputStream()) {
      return json.readValue(file, new TypeReference<>() {});
    } catch (IOException ex) {
      throw new IllegalStateException(ex);
    }
  }

  private static String text(String typed) {
    return typed == null || typed.isBlank() ? null : typed.trim();
  }

  private static String color(String typed) {
    return text(typed) == null ? null : typed.trim().toLowerCase();
  }
}
