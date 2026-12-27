package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.support.Api;
import com.ironman.support.Person;
import com.ironman.support.Shop;
import com.ironman.support.TestDatabase;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * The busiest day the shop can think of, 150 orders, after a year of 50 orders a day. It takes a minute and fills the
 * test database, so it runs only when it is asked for: {@code mvn test -Dtest=LoadTest -Dload=true}
 */
@EnabledIfSystemProperty(named = "load", matches = "true")
class LoadTest extends ApiTest {
  private static final int ORDERS = 150, AT_THE_SAME_TIME = 12, OLD_ORDERS = 18_000;
  private final Map<String, Queue<Long>> times = new ConcurrentHashMap<>();

  @Test
  void aDayWith150OrdersAfterAYear() throws Exception {
    var shop = shop();
    var first = customer();
    for (int i = 0; i < 4; i++) {
      shop.deliveredOrder(first);
    }
    UUID mixed = shop.packed(first, shop.item(1, "Suit (coat and trousers)", "Dry Clean"), shop.item(4, "Shirt", "Wash+Iron"), shop.item(6, "Pant", "Iron"));
    var due = shop.seenByOffice(mixed).money("$.money.due");
    shop.handOut(mixed, due).ok();
    shop.handOver(mixed, due, due, null, null).ok();
    TestDatabase.asAdministrator(year().formatted(OLD_ORDERS / 5));
    System.out.println("LOAD orders in the books: " + db.queryForObject("select count(*) from orders", Long.class) + ", pieces: "
        + db.queryForObject("select count(*) from pieces", Long.class));

    Api.clock = (request, nanos) -> times.computeIfAbsent(request.method() + " " + request.uri().getPath().substring(7)
        .replaceAll("[0-9a-f]{8}-[0-9a-f-]{27}", "{id}").replaceAll("/bags/\\w+/", "/bags/{number}/"), path -> new ConcurrentLinkedQueue<>()).add(nanos);
    long begin = System.nanoTime();
    var workers = Executors.newFixedThreadPool(AT_THE_SAME_TIME + 1);
    try {
      List<Future<?>> day = new ArrayList<>(IntStream.range(0, ORDERS).<Future<?>>mapToObj(n -> workers.submit(() -> oneOrder(shop, n))).toList());
      var screens = workers.submit(() -> {
        while (!Thread.currentThread().isInterrupted() && day.stream().anyMatch(order -> !order.isDone())) {
          everyScreen(shop);
        }
      });
      var problems = new ArrayList<String>();
      for (var order : day) {
        try {
          order.get();
        } catch (ExecutionException ex) {
          problems.add(String.valueOf(ex.getCause().getMessage()));
        }
      }
      long seconds = (System.nanoTime() - begin) / 1_000_000_000;
      screens.get();
      for (int i = 0; i < 5; i++) {
        everyScreen(shop); // now with the whole day in the books
      }
      print(seconds, problems);
      assertThat(problems).isEmpty();
    } finally {
      Api.clock = (request, nanos) -> {};
      workers.shutdownNow();
    }
    var slow = times.entrySet().stream().filter(entry -> at(entry.getValue(), 95) > 1000).map(Map.Entry::getKey).toList();
    assertThat(slow).as("answers that take longer than a second").isEmpty();
  }

  /** From the booking to the money, by the hands of everybody who takes part. */
  private void oneOrder(Shop shop, int n) {
    Person customer = customer();
    UUID order = n % 3 == 0 ? shop.packed(customer, shop.item(1, "Suit (coat and trousers)", "Dry Clean"), shop.item(5, "Shirt", "Wash+Iron"))
        : shop.packed(customer, shop.item(3 + n % 4, "Shirt", "Iron"), shop.item(2, "Pant", "Wash+Iron"));
    var due = shop.seenBy(customer, order).money("$.money.due");
    shop.handOut(order, due).ok();
    shop.handOver(order, due, due, null, null).ok();
    assertThat(shop.seenBy(customer, order).text("$.status")).isEqualTo("delivered");
  }

  /** What the office, the shop floor and the delivery man look at all day. */
  private void everyScreen(Shop shop) {
    String week = "?from=" + Shop.day(-7) + "&to=" + Shop.day(0);
    RightsTest.TABLE.values().stream().flatMap(String::lines).map(String::trim).filter(line -> line.startsWith("GET ") && !line.contains("{"))
        .map(line -> line.substring(4)).distinct().forEach(path -> {
          for (Person person : List.of(shop.owner(), shop.shiftLead(), shop.delivery())) {
            if (person.api().get(path + (path.contains("report") || path.contains("history") || path.contains("expenses") ? week : "")).status() == 200) {
              return;
            }
          }
        });
  }

  private void print(long seconds, List<String> problems) {
    long calls = times.values().stream().mapToLong(Queue::size).sum();
    System.out.printf("LOAD %d orders in %d seconds, %d requests, %d a second, %d problems%n", ORDERS, seconds, calls, calls / Math.max(1, seconds), problems.size());
    problems.stream().distinct().limit(5).forEach(problem -> System.out.println("LOAD problem " + problem));
    times.entrySet().stream().sorted((a, b) -> Long.compare(at(b.getValue(), 95), at(a.getValue(), 95))).limit(40).forEach(entry -> System.out.printf(
        "LOAD %5d ms half, %5d ms 95%%, %5d ms slowest, %5d times  %s%n", at(entry.getValue(), 50), at(entry.getValue(), 95), at(entry.getValue(), 100), entry.getValue().size(), entry.getKey()));
  }

  /** So many percent of the answers were not slower than this, in milliseconds. */
  private static long at(Queue<Long> nanos, int percent) {
    var sorted = nanos.stream().sorted().toList();
    return sorted.get(Math.min(sorted.size() - 1, sorted.size() * percent / 100)) / 1_000_000;
  }

  private static String year() throws IOException {
    try (var file = LoadTest.class.getResourceAsStream("/a-year-of-orders.sql")) {
      return new String(file.readAllBytes(), StandardCharsets.UTF_8);
    }
  }
}
