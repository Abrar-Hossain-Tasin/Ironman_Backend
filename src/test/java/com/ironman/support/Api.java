package com.ironman.support;

import com.jayway.jsonpath.Configuration;
import com.jayway.jsonpath.JsonPath;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/** One phone or browser. Talks to the running backend the way the website does, with cookies and the security token. */
public final class Api {
  /** Told how long every answer took. */
  public static volatile BiConsumer<HttpRequest, Long> clock = (request, nanos) -> {};
  private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
  private static final AtomicInteger COUNT = new AtomicInteger();

  private final String base;
  /** Everybody has an address of their own, so that one test does not use up the sign-in tries of another. */
  private final String address;
  private final Map<String, String> cookies = new TreeMap<>();
  private String securityToken;
  /** Set, if this is the app and not a browser. It shows a token instead of cookies. */
  private String appVersion;
  private String token;

  public Api(int port) {
    this("http://127.0.0.1:" + port + "/api/v1");
  }

  private Api(String base) {
    int number = COUNT.incrementAndGet();
    this.base = base;
    this.address = "10.1." + number / 250 + "." + (1 + number % 250);
  }

  public Answer get(String path) {
    return send("GET", path, null);
  }

  /** The fields are given as name, value, name, value. */
  public Answer post(String path, Object... fields) {
    return send("POST", path, fields(fields));
  }

  public Answer post(String path, Map<String, Object> body) {
    return send("POST", path, body);
  }

  public Answer put(String path, Map<String, Object> body) {
    return send("PUT", path, body);
  }

  public Answer put(String path, Object... fields) {
    return send("PUT", path, fields(fields));
  }

  public Answer patch(String path, Object... fields) {
    return send("PATCH", path, fields(fields));
  }

  public Answer delete(String path) {
    return send("DELETE", path, null);
  }

  public static Map<String, Object> fields(Object... namesAndValues) {
    var fields = new LinkedHashMap<String, Object>();
    for (int i = 0; i < namesAndValues.length; i += 2) {
      Object value = namesAndValues[i + 1];
      boolean asItIs = value == null || value instanceof Number || value instanceof Boolean
          || value instanceof Map || value instanceof List;
      fields.put((String) namesAndValues[i], asItIs ? value : value.toString());
    }
    return fields;
  }

  public static String json(Object value) {
    return Configuration.defaultConfiguration().jsonProvider().toJson(value);
  }

  public Api asApp(String version) {
    appVersion = version;
    return this;
  }

  public Api withToken(String shortToken) {
    token = shortToken;
    return this;
  }

  public Map<String, String> cookies() {
    return cookies;
  }

  /** Somebody else with a copy of the cookies as they are now. */
  public Api copy() {
    var copy = new Api(base);
    copy.cookies.putAll(cookies);
    copy.securityToken = securityToken;
    copy.appVersion = appVersion;
    copy.token = token;
    return copy;
  }

  public Answer send(String method, String path, Map<String, Object> body) {
    if (!method.equals("GET") && securityToken == null && appVersion == null) {
      securityToken = get("/auth/csrf").ok().text("$.csrfToken");
    }
    var request = request(path).header("Content-Type", "application/json");
    if (!method.equals("GET") && securityToken != null) {
      request.header("X-CSRF-Token", securityToken);
    }
    return send(request.method(method,
        body == null || body.isEmpty() ? BodyPublishers.noBody() : BodyPublishers.ofString(json(body))));
  }

  /** A photo, as the phone sends it. */
  public Answer upload(String path, byte[] file, Instant takenAt) {
    if (securityToken == null && appVersion == null) {
      securityToken = get("/auth/csrf").ok().text("$.csrfToken");
    }
    String edge = "----edge" + UUID.randomUUID();
    var body = new ByteArrayOutputStream();
    body.writeBytes(("--" + edge + "\r\nContent-Disposition: form-data; name=\"takenAt\"\r\n\r\n" + takenAt + "\r\n--" + edge
        + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"photo.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n").getBytes(StandardCharsets.UTF_8));
    body.writeBytes(file);
    body.writeBytes(("\r\n--" + edge + "--\r\n").getBytes(StandardCharsets.UTF_8));
    var request = request(path).header("Content-Type", "multipart/form-data; boundary=" + edge);
    if (securityToken != null) {
      request.header("X-CSRF-Token", securityToken);
    }
    return send(request.POST(BodyPublishers.ofByteArray(body.toByteArray())));
  }

  /** For requests that the website never sends: own headers, a body that is not JSON, no security token. */
  public HttpRequest.Builder request(String path) {
    var request = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(20))
        .header("X-Forwarded-For", address);
    if (appVersion != null) {
      request.header("X-App-Version", appVersion);
    }
    if (token != null) {
      request.header("Authorization", "Bearer " + token);
    }
    if (!cookies.isEmpty()) {
      request.header("Cookie", String.join("; ",
          cookies.entrySet().stream().map(cookie -> cookie.getKey() + "=" + cookie.getValue()).toList()));
    }
    return request;
  }

  public Answer send(HttpRequest.Builder builder) {
    var request = builder.build();
    try {
      long begin = System.nanoTime();
      HttpResponse<byte[]> response = HTTP.send(request, BodyHandlers.ofByteArray());
      clock.accept(request, System.nanoTime() - begin);
      for (String cookie : response.headers().allValues("Set-Cookie")) {
        String[] parts = cookie.split(";", 2)[0].split("=", 2);
        if (parts[1].isEmpty()) {
          cookies.remove(parts[0]);
        } else {
          cookies.put(parts[0], parts[1]);
        }
      }
      securityToken = cookies.getOrDefault("ironman_csrf_token", securityToken);
      return new Answer(request.method() + " " + request.uri().getPath(), response.statusCode(), response.headers(),
          response.body());
    } catch (IOException ex) {
      throw new IllegalStateException(request.method() + " " + request.uri() + " got no answer", ex);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(ex);
    }
  }

  /** What the backend answered. */
  public record Answer(String request, int status, HttpHeaders headers, byte[] body) {

    public Answer ok() {
      if (status / 100 != 2) {
        throw new AssertionError(request + " should work, but answered " + status + ": " + text());
      }
      return this;
    }

    public Answer refused(int expected) {
      if (status != expected) {
        throw new AssertionError(request + " should be refused with " + expected + ", but answered " + status + ": " + text());
      }
      return this;
    }

    public String text() {
      return new String(body, StandardCharsets.UTF_8);
    }

    public <T> T read(String path) {
      return JsonPath.read(text(), path);
    }

    public String text(String path) {
      Object value = read(path);
      return value == null ? null : value.toString();
    }

    public BigDecimal money(String path) {
      return new BigDecimal(text(path));
    }

    public UUID id() {
      return UUID.fromString(text("$.id"));
    }
  }
}
