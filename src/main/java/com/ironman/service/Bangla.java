package com.ironman.service;

import com.ironman.model.Area;
import com.ironman.model.ClothingType;
import com.ironman.model.ListWord;
import com.ironman.model.ServiceCategory;
import com.ironman.model.ShopIdentity;
import com.ironman.model.ShopText;
import com.ironman.repository.AreaRepository;
import com.ironman.repository.ClothingTypeRepository;
import com.ironman.repository.ListWordRepository;
import com.ironman.repository.ServiceCategoryRepository;
import com.ironman.repository.ShopTextRepository;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntFunction;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Says a message in Bangla. The code writes every message in English, and {@code texts/messages.bn.json} has the Bangla of
 * each sentence, with {0} and {1} for what changes. What a person has typed stays as it is.
 */
@Slf4j
@Component
public class Bangla {
  /** The end of a sentence, but not the dot of "Md. Karim". */
  private static final Pattern SENTENCES = Pattern.compile("(?<=[.!?])(?<!\\b(?:Md|Mr|Mrs|Ms|Dr|Mst)\\.) (?=\\S)");
  private static final Pattern ENGLISH = Pattern.compile("[a-z]{2,} [a-z]{2,}");
  private static final Pattern PLACE = Pattern.compile("\\{(\\d)}");
  private static final Pattern MONEY = Pattern.compile("BDT (-?[\\d.,]*\\d)");
  private static final Pattern DAY = Pattern.compile("(?:(Mon|Tue|Wed|Thu|Fri|Sat|Sun) )?(\\d{1,2}) (Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)\\b");
  private static final Pattern HOURS = Pattern.compile("\\b(\\d{1,2})(?::(\\d{2}))? (am|pm) – (\\d{1,2})(?::(\\d{2}))? (am|pm)\\b");
  private static final Pattern CLOCK = Pattern.compile("\\b(\\d{1,2}):(\\d{2}) (am|pm)\\b");
  private static final Map<String, String> WORDS = Map.ofEntries(
      Map.entry("Mon", "সোম"), Map.entry("Tue", "মঙ্গল"), Map.entry("Wed", "বুধ"), Map.entry("Thu", "বৃহস্পতি"),
      Map.entry("Fri", "শুক্র"), Map.entry("Sat", "শনি"), Map.entry("Sun", "রবি"),
      Map.entry("Jan", "জানুয়ারি"), Map.entry("Feb", "ফেব্রুয়ারি"), Map.entry("Mar", "মার্চ"), Map.entry("Apr", "এপ্রিল"),
      Map.entry("May", "মে"), Map.entry("Jun", "জুন"), Map.entry("Jul", "জুলাই"), Map.entry("Aug", "আগস্ট"),
      Map.entry("Sep", "সেপ্টেম্বর"), Map.entry("Oct", "অক্টোবর"), Map.entry("Nov", "নভেম্বর"), Map.entry("Dec", "ডিসেম্বর"));

  /** So begins the key of a sentence that the office has written itself, see {@link ShopText}. */
  static final String OWN_WORDS = "message.";

  /** @param key the English sentence with its places */
  private record Sentence(String key, Pattern english, List<Integer> places, String bangla, boolean stop, int letters) {}

  private final Map<String, String> exact = new HashMap<>();
  private final List<Sentence> withPlaces = new ArrayList<>();
  private final ClothingTypeRepository clothes;
  private final ServiceCategoryRepository services;
  private final AreaRepository areas;
  private final ListWordRepository listWords;
  private final ShopTextRepository texts;
  private final Brand brand;

  public Bangla(ObjectMapper json, ClothingTypeRepository clothes, ServiceCategoryRepository services, AreaRepository areas, ListWordRepository listWords,
                ShopTextRepository texts, Brand brand) throws IOException {
    this.clothes = clothes;
    this.services = services;
    this.areas = areas;
    this.listWords = listWords;
    this.texts = texts;
    this.brand = brand;
    try (var file = new ClassPathResource("texts/messages.bn.json").getInputStream()) {
      json.readValue(file, new TypeReference<Map<String, String>>() {}).forEach(this::add);
    }
    // The most exact one first: "{0} is on the way to you" before "{0} is {1}"
    withPlaces.sort(Comparator.comparingInt(Sentence::letters).reversed());
  }

  private void add(String english, String bangla) {
    Matcher place = PLACE.matcher(english);
    var places = new ArrayList<Integer>();
    var pattern = new StringBuilder();
    int done = 0;
    while (place.find()) {
      pattern.append(Pattern.quote(english.substring(done, place.start()))).append("(.+?)");
      places.add(Integer.valueOf(place.group(1)));
      done = place.end();
    }
    if (places.isEmpty()) {
      exact.put(english, bangla);
    } else {
      pattern.append(Pattern.quote(english.substring(done)));
      withPlaces.add(new Sentence(english, Pattern.compile(pattern.toString()), places, bangla, english.endsWith("."), english.length() - 3 * places.size()));
    }
  }

  /** In the language of the person. */
  public String in(String language, String english) {
    return "en".equals(language) ? english : say(english, Map.of());
  }

  /** The same for a customer: a sentence that the office has written itself comes in its words, in English too. */
  public String forCustomer(String language, String english) {
    boolean inEnglish = "en".equals(language);
    var own = new HashMap<String, String>();
    for (ShopText text : texts.findNewest(OWN_WORDS)) {
      String words = inEnglish ? text.getEnglish() : text.getBangla();
      if (words != null) {
        own.put(text.getKey().substring(OWN_WORDS.length()), words);
      }
    }
    if (!inEnglish) {
      return say(english, own);
    }
    return own.isEmpty() || english == null ? english : bySentence(english, sentence -> inOwnEnglish(sentence, own));
  }

  /** The Bangla of a sentence with its places, as the system brings it. */
  String standardOf(String english) {
    return exact.containsKey(english) ? exact.get(english)
        : withPlaces.stream().filter(sentence -> sentence.key().equals(english)).map(Sentence::bangla).findFirst().orElseThrow(() -> new IllegalArgumentException(english));
  }

  private String inOwnEnglish(String english, Map<String, String> own) {
    if (exact.containsKey(english)) {
      return own.getOrDefault(english, english);
    }
    var found = find(english);
    if (found.isEmpty() || !own.containsKey(found.get().getKey().key())) {
      return english;
    }
    Matcher values = found.get().getValue();
    return filled(own.get(found.get().getKey().key()), found.get().getKey().places(), place -> values.group(place));
  }

  private static String bySentence(String text, UnaryOperator<String> how) {
    return text.lines().map(line -> Arrays.stream(SENTENCES.split(line)).map(how).collect(Collectors.joining(" "))).collect(Collectors.joining("\n"));
  }

  /** Several lines and sentences. */
  private String say(String english, Map<String, String> own) {
    if (english == null || english.isBlank()) {
      return english;
    }
    var names = new Names(own);
    String bangla = bySentence(english, sentence -> part(sentence, names));
    if (ENGLISH.matcher(bangla).find()) {
      log.debug("Still English: {}", bangla); // switch it on in a test to find messages without Bangla
    }
    return bangla;
  }

  private String part(String english, Names names) {
    String known = exact.containsKey(english) ? names.own.getOrDefault(english, exact.get(english)) : names.get(english);
    if (known != null) {
      return known;
    }
    // "Pickup {0}." before "Pickup {0}, {1}", if there is a full stop
    var found = find(english);
    if (found.isPresent()) {
      Sentence sentence = found.get().getKey();
      Matcher values = found.get().getValue();
      return filled(names.own.getOrDefault(sentence.key(), sentence.bangla()), sentence.places(), place -> part(values.group(place), names));
    }
    // "Shirt, Wash and iron: what somebody has typed"
    int typed = english.indexOf(": ");
    if (typed > 0) {
      return part(english.substring(0, typed), names) + ": " + part(english.substring(typed + 2), names);
    }
    if (english.endsWith(".")) {
      String without = english.substring(0, english.length() - 1);
      String bangla = part(without, names);
      return bangla.equals(without) ? english : bangla + "।";
    }
    String money = MONEY.matcher(list(english, names)).replaceAll("$1 টাকা");
    String days = DAY.matcher(money).replaceAll(day -> Matcher.quoteReplacement(
        (day.group(1) == null ? "" : WORDS.get(day.group(1)) + " ") + day.group(2) + " " + WORDS.get(day.group(3))));
    String hours = HOURS.matcher(days).replaceAll(time -> hour(time.group(1), time.group(2), time.group(3)) + " – " + hour(time.group(4), time.group(5), time.group(6)));
    return CLOCK.matcher(hours).replaceAll(time -> hour(time.group(1), time.group(2), time.group(3)));
  }

  /** "Shirt, Wash and iron, tag 12". A name can have a comma of its own: "Sector 4, Block A to D". */
  private String list(String english, Names names) {
    String[] pieces = english.split(", ");
    var words = new ArrayList<String>();
    int first = 0;
    while (first < pieces.length) {
      int end = pieces.length;
      while (end > first + 1 && names.get(together(pieces, first, end)) == null) {
        end--;
      }
      words.add(word(together(pieces, first, end), names));
      first = end;
    }
    return String.join(", ", words);
  }

  private static String together(String[] pieces, int first, int end) {
    return String.join(", ", Arrays.copyOfRange(pieces, first, end));
  }

  /** "8 pm" is "রাত 8টা", as people say it and as the pages write it. */
  private static String hour(String hour, String minutes, String half) {
    int h = Integer.parseInt(hour) % 12 + ("pm".equals(half) ? 12 : 0);
    String part = h < 4 || h >= 20 ? "রাত" : h < 6 ? "ভোর" : h < 12 ? "সকাল" : h < 15 ? "দুপুর" : h < 18 ? "বিকাল" : "সন্ধ্যা";
    return part + " " + hour + (minutes == null ? "টা" : ":" + minutes);
  }

  /** The sentence that fits. With a full stop one that has it too comes first. */
  private Optional<Map.Entry<Sentence, Matcher>> find(String english) {
    for (boolean sameEnd : new boolean[] {true, false}) {
      for (Sentence candidate : withPlaces) {
        Matcher found = candidate.english().matcher(english);
        if (sameEnd == (candidate.stop() == english.endsWith(".")) && found.matches()) {
          return Optional.of(Map.entry(candidate, found));
        }
      }
    }
    return Optional.empty();
  }

  /** @param value of the first, second … place in the English sentence */
  private static String filled(String words, List<Integer> places, IntFunction<String> value) {
    var values = new HashMap<String, String>();
    for (int i = 0; i < places.size(); i++) {
      values.put(places.get(i).toString(), value.apply(i + 1));
    }
    return PLACE.matcher(words).replaceAll(place -> Matcher.quoteReplacement(values.getOrDefault(place.group(1), place.group())));
  }

  private String word(String piece, Names names) {
    if (piece.matches("tag \\d+")) {
      return "ট্যাগ " + piece.substring(4);
    }
    String name = exact.containsKey(piece) ? exact.get(piece) : names.get(piece);
    return name == null ? piece : name;
  }

  /** The clothes, the work, the areas, the lists and the shop have their Bangla name in the office. Read only if a text needs them. */
  private class Names {
    private final Map<String, String> own;
    private Map<String, String> all;

    /** @param own sentences of the office */
    Names(Map<String, String> own) {
      this.own = own;
    }

    String get(String english) {
      if (all == null) {
        all = new HashMap<>();
        for (Area area : areas.findAll()) {
          all.put(area.getName(), area.getNameBn());
        }
        for (ServiceCategory service : services.findAll()) {
          all.put(service.getName(), service.getNameBn());
        }
        for (ClothingType type : clothes.findAll()) {
          all.put(type.getName(), type.getNameBn());
        }
        for (ListWord word : listWords.findAll()) {
          all.putIfAbsent(word.getName(), word.getNameBn());
        }
        ShopIdentity shop = brand.identity();
        if (shop.getNameBn() != null) {
          all.put(brand.name(), shop.getNameBn());
        }
        if (shop.getTaglineBn() != null) {
          all.put(brand.tagline(), shop.getTaglineBn());
        }
      }
      return all.get(english);
    }
  }
}
