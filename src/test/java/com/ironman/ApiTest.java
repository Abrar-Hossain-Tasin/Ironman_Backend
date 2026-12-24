package com.ironman;

import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.repository.UserRepository;
import com.ironman.support.Api;
import com.ironman.support.Outbox;
import com.ironman.support.Person;
import com.ironman.support.Shop;
import com.ironman.support.TestDatabase;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Starts the real backend once for all tests, on an empty database of its own, and uses it over HTTP
 * with real sign-ins. Nothing is mocked except that e-mails are kept instead of sent.
 */
@Import(Outbox.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class ApiTest {
  protected static final String PASSWORD = "Test-only-pass-1";
  private static final AtomicInteger COUNT = new AtomicInteger();
  private static Shop shop;
  private static int shopPort;

  @Value("${local.server.port}")
  private int port;
  @Autowired
  private UserRepository users;
  @Autowired
  private PasswordEncoder passwords;
  @Autowired
  protected JdbcTemplate db;
  @Autowired
  protected Outbox outbox;

  @DynamicPropertySource
  static void settings(DynamicPropertyRegistry settings) {
    String database = TestDatabase.empty();
    settings.add("spring.datasource.url", () -> database);
    settings.add("spring.datasource.username", () -> TestDatabase.BACKEND);
    settings.add("spring.datasource.password", () -> TestDatabase.PASSWORD);
    settings.add("spring.flyway.user", () -> TestDatabase.OWNER);
    settings.add("spring.flyway.password", () -> TestDatabase.PASSWORD);
    settings.add("app.payments.webhooks.providers.bkash.secret", () -> "test-only-bkash-secret");
  }

  /** A phone or browser that is not signed in. */
  protected Api visitor() {
    return new Api(port);
  }

  /** A new customer who has just registered. */
  protected Person customer() {
    int number = COUNT.incrementAndGet();
    String name = "Customer " + number;
    String email = "customer" + number + "@test.local";
    String phone = "017%08d".formatted(number);
    var api = visitor();
    var answer = api.post("/auth/register", "fullName", name, "email", email, "phone", phone, "password", PASSWORD).ok();
    return new Person(UUID.fromString(answer.text("$.user.id")), name, email, phone, api);
  }

  /** A new member of the staff, signed in. */
  protected Person staff(UserRole role) {
    int number = COUNT.incrementAndGet();
    var user = new User();
    user.setFullName("Staff " + number + " " + role);
    user.setEmail("staff" + number + "@test.local");
    user.setPhone("018%08d".formatted(number));
    user.setPasswordHash(passwords.encode(PASSWORD));
    user.setRole(role);
    user.setEmailVerified(true);
    user = users.save(user);
    var api = visitor();
    api.post("/auth/login", "email", user.getEmail(), "password", PASSWORD).ok();
    return new Person(user.getId(), user.getFullName(), user.getEmail(), user.getPhone(), api);
  }

  /** The people of the shop. The same ones for all tests. */
  protected Shop shop() {
    synchronized (ApiTest.class) {
      if (shop == null || shopPort != port) {
        shopPort = port;
        shop = new Shop(staff(UserRole.admin), staff(UserRole.delivery_man), staff(UserRole.delivery_man),
            staff(UserRole.wash_man), staff(UserRole.iron_man), staff(UserRole.dry_clean_man));
      }
      return shop;
    }
  }
}
