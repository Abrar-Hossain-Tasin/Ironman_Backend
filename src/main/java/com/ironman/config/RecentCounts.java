package com.ironman.config;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/** Counts how often something happened in the last minutes. In memory, because there is one backend. */
public class RecentCounts {
  private static final int MANY_KEYS = 10_000;

  private final Duration window;
  private final Map<String, ArrayDeque<Instant>> times = new HashMap<>();

  public RecentCounts(Duration window) {
    this.window = window;
  }

  /** How long to wait, if it already happened this often. Zero means: go on. */
  public synchronized Duration waitTime(String key, int most) {
    Instant now = Instant.now();
    var recent = times.get(key);
    while (recent != null && !recent.isEmpty() && recent.peekFirst().isBefore(now.minus(window))) {
      recent.pollFirst();
    }
    return recent == null || recent.size() < most
        ? Duration.ZERO
        : window.minus(Duration.between(recent.peekFirst(), now));
  }

  public synchronized void add(String key) {
    Instant now = Instant.now();
    if (times.size() > MANY_KEYS) {
      times.values().removeIf(recent -> recent.isEmpty() || recent.peekLast().isBefore(now.minus(window)));
    }
    times.computeIfAbsent(key, any -> new ArrayDeque<>()).addLast(now);
  }

  /** Adds one, unless it already happened too often. Then it gives the time to wait. */
  public synchronized Duration addUnless(String key, int most) {
    Duration wait = waitTime(key, most);
    if (wait.isZero()) {
      add(key);
    }
    return wait;
  }

  public synchronized void forget(String key) {
    times.remove(key);
  }
}
