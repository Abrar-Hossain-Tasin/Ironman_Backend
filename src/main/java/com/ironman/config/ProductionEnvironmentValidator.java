package com.ironman.config;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.core.env.Environment;

public final class ProductionEnvironmentValidator {
  private ProductionEnvironmentValidator() {
  }

  public static void validate(Environment environment) {
    if (!shouldValidate(environment)) {
      return;
    }

    List<String> errors = new ArrayList<>();
    requireDatabase(environment, errors);
    requireSecret(environment, "app.jwt.secret", "JWT_SECRET", errors);
    requireAllowedOrigins(environment, errors);
    requireTrue(environment, "app.auth.cookies.secure", "AUTH_COOKIE_SECURE", errors);
    requireSameSite(environment, errors);
    requirePaymentsIfEnabled(environment, errors);
    requireSentryIfEnabled(environment, errors);
    requireMailIfEnabled(environment, errors);
    requireRealSenders(environment, errors);
    requireKeyOfFirebase(environment, errors);
    requireLastingPhotos(environment, errors);
    if (!property(environment, "app.auth.servers-in-front").matches("[1-9]")) {
      errors.add("SERVERS_IN_FRONT must say how many servers stand between the internet and the backend, or all customers count as one at the sign-in.");
    }
    if (Boolean.parseBoolean(environment.getProperty("app.auth.show-codes", "false"))) {
      errors.add("SHOW_CODES must be false in production. Anybody could take over any account with it.");
    }

    if (!errors.isEmpty()) {
      throw new IllegalStateException(
          "Production environment is not ready:\n- " + String.join("\n- ", errors));
    }
  }

  private static boolean shouldValidate(Environment environment) {
    boolean prodProfile = Arrays.stream(environment.getActiveProfiles())
        .anyMatch(profile -> profile.equalsIgnoreCase("prod") || profile.equalsIgnoreCase("production"));
    boolean strict = Boolean.parseBoolean(environment.getProperty("STRICT_ENV_VALIDATION", "false"));
    boolean render = hasText(environment.getProperty("RENDER_SERVICE_ID"));
    return prodProfile || strict || render;
  }

  private static void requireDatabase(Environment environment, List<String> errors) {
    String url = property(environment, "spring.datasource.url");
    String username = property(environment, "spring.datasource.username");
    String password = property(environment, "spring.datasource.password");

    if (isPlaceholder(url)) {
      errors.add("SPRING_DATASOURCE_URL or SUPABASE_DB_URL must be set.");
    } else if (containsLocalhost(url)) {
      errors.add("SPRING_DATASOURCE_URL must not point to localhost in production.");
    }

    if (isPlaceholder(username)) {
      errors.add("SPRING_DATASOURCE_USERNAME or SUPABASE_DB_USERNAME must be set.");
    }
    if (isPlaceholder(password)) {
      errors.add("SPRING_DATASOURCE_PASSWORD or SUPABASE_DB_PASSWORD must be set.");
    }

    String owner = property(environment, "spring.flyway.user");
    if (isPlaceholder(owner) || owner.equals(username)) {
      errors.add("SPRING_FLYWAY_USER must be the owner of the tables, and not the login of the backend.");
    }
    if (isPlaceholder(property(environment, "spring.flyway.password"))) {
      errors.add("SPRING_FLYWAY_PASSWORD must be set.");
    }
  }

  private static void requireAllowedOrigins(Environment environment, List<String> errors) {
    String origins = property(environment, "app.cors.allowed-origins");
    if (isPlaceholder(origins)) {
      errors.add("ALLOWED_ORIGINS must include the deployed frontend origin.");
      return;
    }

    List<String> unsafeOrigins = Arrays.stream(origins.split(","))
        .map(String::trim)
        .filter(origin -> origin.equals("*") || containsLocalhost(origin) || !origin.startsWith("https://"))
        .toList();

    if (!unsafeOrigins.isEmpty()) {
      errors.add("ALLOWED_ORIGINS must only contain HTTPS production origins: " + unsafeOrigins);
    }
  }

  private static void requireTrue(
      Environment environment,
      String propertyKey,
      String envName,
      List<String> errors
  ) {
    boolean enabled = Boolean.parseBoolean(environment.getProperty(propertyKey, "false"));
    if (!enabled) {
      errors.add(envName + " must be true in production.");
    }
  }

  /** Lax if website and backend share one web address (www.shop.com and api.shop.com), None if they do not. Then iPhones cannot sign in. */
  private static void requireSameSite(Environment environment, List<String> errors) {
    if (!property(environment, "app.auth.cookies.same-site").matches("(?i)lax|none")) {
      errors.add("AUTH_COOKIE_SAME_SITE must be Lax, or None if the website and the backend have different web addresses.");
    }
  }

  /** With a test sender the messages are only written down, and no customer hears anything. */
  private static void requireRealSenders(Environment environment, List<String> errors) {
    if (Boolean.parseBoolean(environment.getProperty("app.messages.test-senders", "false"))) {
      return;
    }
    Map.of("app.sms.enabled", "SMS_ENABLED", "app.push.enabled", "PUSH_ENABLED", "app.mail.enabled", "MAIL_ENABLED").forEach((key, name) -> {
      if (!Boolean.parseBoolean(environment.getProperty(key, "false"))) {
        errors.add(name + " must be true in production, or ALLOW_TEST_SENDERS if nobody shall get messages on this way yet.");
      }
    });
  }

  private static void requireKeyOfFirebase(Environment environment, List<String> errors) {
    if (Boolean.parseBoolean(environment.getProperty("app.push.enabled", "false")) && property(environment, "app.push.key-file").isBlank()) {
      errors.add("PUSH_KEY_FILE must be set in production when PUSH_ENABLED is true.");
    }
  }

  /** Most servers forget their own disk with every new version. */
  private static void requireLastingPhotos(Environment environment, List<String> errors) {
    if (property(environment, "app.photos.store").equals("supabase")) {
      if (property(environment, "app.photos.supabase.url").isBlank() || property(environment, "app.photos.supabase.key").isBlank()) {
        errors.add("SUPABASE_URL and SUPABASE_SERVICE_KEY must be set in production when PHOTO_STORE is supabase.");
      }
    } else if (!Path.of(property(environment, "app.photos.folder")).isAbsolute()) {
      errors.add("PHOTO_STORE must be supabase in production, or PHOTO_FOLDER a full path on a disk that is kept and backed up.");
    }
  }

  private static void requireMailIfEnabled(Environment environment, List<String> errors) {
    boolean mailEnabled = Boolean.parseBoolean(environment.getProperty("app.mail.enabled", "false"));
    if (mailEnabled) {
      requireSecret(environment, "app.mail.api-key", "RESEND_API_KEY", errors);
    }
  }

  private static void requirePaymentsIfEnabled(Environment environment, List<String> errors) {
    boolean paymentsEnabled = Boolean.parseBoolean(environment.getProperty("app.payments.enabled", "false"));
    if (!paymentsEnabled) {
      return;
    }
    requireSecret(environment, "app.payments.webhook-secret", "PAYMENT_WEBHOOK_SECRET", errors);
    requireRawSecret(environment, "PAYMENT_WEBHOOK_BKASH_SECRET", errors);
    requireRawSecret(environment, "PAYMENT_WEBHOOK_NAGAD_SECRET", errors);
    requireRawSecret(environment, "PAYMENT_WEBHOOK_ROCKET_SECRET", errors);
    requireRawSecret(environment, "PAYMENT_WEBHOOK_CARD_SECRET", errors);
  }

  private static void requireSentryIfEnabled(Environment environment, List<String> errors) {
    boolean sentryEnabled = Boolean.parseBoolean(environment.getProperty("app.sentry.enabled", "false"));
    if (sentryEnabled) {
      requireSecret(environment, "sentry.dsn", "SENTRY_DSN", errors);
    }
  }

  private static void requireSecret(
      Environment environment,
      String propertyKey,
      String envName,
      List<String> errors
  ) {
    String value = property(environment, propertyKey);
    if (isPlaceholder(value)) {
      errors.add(envName + " must be set to a real production value.");
    }
  }

  private static void requireRawSecret(
      Environment environment,
      String envName,
      List<String> errors
  ) {
    String value = environment.getProperty(envName, "").trim();
    if (isPlaceholder(value)) {
      errors.add(envName + " must be set to a provider-specific webhook signing secret.");
    }
  }

  private static String property(Environment environment, String key) {
    return environment.getProperty(key, "").trim();
  }

  private static boolean isPlaceholder(String value) {
    if (!hasText(value)) {
      return true;
    }
    String normalized = value.trim().toLowerCase(Locale.ROOT);
    return normalized.equals("replace-me")
        || normalized.contains("replace-with")
        || normalized.contains("dev-secret")
        || normalized.contains("your-project")
        || normalized.contains("example");
  }

  private static boolean containsLocalhost(String value) {
    String normalized = value.toLowerCase(Locale.ROOT);
    return normalized.contains("localhost")
        || normalized.contains("127.0.0.1")
        || normalized.contains("0.0.0.0")
        || normalized.contains("[::1]");
  }

  private static boolean hasText(String value) {
    return value != null && !value.trim().isEmpty();
  }
}
