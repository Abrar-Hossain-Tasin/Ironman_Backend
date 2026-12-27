package com.ironman.service;

import com.ironman.model.Area;
import com.ironman.model.ClothingType;
import com.ironman.model.ServiceCategory;
import com.ironman.repository.AreaRepository;
import com.ironman.repository.ClothingTypeRepository;
import com.ironman.repository.ServiceCategoryRepository;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
  private static final Map<String, String> WORDS = Map.ofEntries(
      Map.entry("Mon", "সোম"), Map.entry("Tue", "মঙ্গল"), Map.entry("Wed", "বুধ"), Map.entry("Thu", "বৃহস্পতি"),
      Map.entry("Fri", "শুক্র"), Map.entry("Sat", "শনি"), Map.entry("Sun", "রবি"),
      Map.entry("Jan", "জানুয়ারি"), Map.entry("Feb", "ফেব্রুয়ারি"), Map.entry("Mar", "মার্চ"), Map.entry("Apr", "এপ্রিল"),
      Map.entry("May", "মে"), Map.entry("Jun", "জুন"), Map.entry("Jul", "জুলাই"), Map.entry("Aug", "আগস্ট"),
      Map.entry("Sep", "সেপ্টেম্বর"), Map.entry("Oct", "অক্টোবর"), Map.entry("Nov", "নভেম্বর"), Map.entry("Dec", "ডিসেম্বর"));

  private record Sentence(Pattern english, List<Integer> places, String bangla, boolean stop, int letters) {}

  private final Map<String, String> exact = new HashMap<>();
  private final List<Sentence> withPlaces = new ArrayList<>();
  private final ClothingTypeRepository clothes;
  private final ServiceCategoryRepository services;
  private final AreaRepository areas;

  public Bangla(ObjectMapper json, ClothingTypeRepository clothes, ServiceCategoryRepository services, AreaRepository areas) throws IOException {
    this.clothes = clothes;
    this.services = services;
    this.areas = areas;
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
      withPlaces.add(new Sentence(Pattern.compile(pattern.toString()), places, bangla, english.endsWith("."), english.length() - 3 * places.size()));
    }
  }

  /** In the language of the person. */
  public String in(String language, String english) {
    return "en".equals(language) ? english : say(english);
  }

  /** Several lines and sentences. */
  private String say(String english) {
    if (english == null || english.isBlank()) {
      return english;
    }
    var names = new Names();
    String bangla = english.lines()
        .map(line -> Arrays.stream(SENTENCES.split(line)).map(sentence -> part(sentence, names)).collect(Collectors.joining(" ")))
        .collect(Collectors.joining("\n"));
    if (ENGLISH.matcher(bangla).find()) {
      log.debug("Still English: {}", bangla); // switch it on in a test to find messages without Bangla
    }
    return bangla;
  }

  private String part(String english, Names names) {
    String known = exact.containsKey(english) ? exact.get(english) : names.get(english);
    if (known != null) {
      return known;
    }
    // "Pickup {0}." before "Pickup {0}, {1}", if there is a full stop
    String found = inPlaces(english, names, true);
    if (found == null) {
      found = inPlaces(english, names, false);
    }
    if (found != null) {
      return found;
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
    return HOURS.matcher(days).replaceAll(time -> hour(time.group(1), time.group(2), time.group(3)) + " – " + hour(time.group(4), time.group(5), time.group(6)));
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

  private String inPlaces(String english, Names names, boolean sameEnd) {
    for (Sentence candidate : withPlaces) {
      Matcher found = candidate.english().matcher(english);
      if (sameEnd == (candidate.stop() == english.endsWith(".")) && found.matches()) {
        String bangla = candidate.bangla();
        for (int i = 0; i < candidate.places().size(); i++) {
          bangla = bangla.replace("{" + candidate.places().get(i) + "}", part(found.group(i + 1), names));
        }
        return bangla;
      }
    }
    return null;
  }

  private String word(String piece, Names names) {
    if (piece.matches("tag \\d+")) {
      return "ট্যাগ " + piece.substring(4);
    }
    String name = exact.containsKey(piece) ? exact.get(piece) : names.get(piece);
    return name == null ? piece : name;
  }

  /** The clothes, the work and the areas have their Bangla name in the price list. Read only if a text needs them. */
  private class Names {
    private Map<String, String> all;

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
      }
      return all.get(english);
    }
  }
}
