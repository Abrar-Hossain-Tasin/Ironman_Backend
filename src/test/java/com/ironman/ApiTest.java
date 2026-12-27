package com.ironman;

import static org.assertj.core.api.Assertions.assertThat;

import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.repository.UserRepository;
import com.ironman.support.Api;
import com.ironman.support.Outbox;
import com.ironman.support.Person;
import com.ironman.support.Shop;
import com.ironman.support.TestDatabase;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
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
 * with real sign-ins. Nothing is mocked except that e-mails and SMS are kept instead of sent.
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
  protected UserRepository users;
  @Autowired
  protected PasswordEncoder passwords;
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
    settings.add("app.sms.codes-a-day", () -> 100_000);
    settings.add("app.auth.servers-in-front", () -> 1); // every visitor of the tests has an address of its own
    settings.add("app.photos.folder", () -> "target/test-photos");
  }

  /** For what the backend does a moment later, for example sending messages. */
  protected static void waitUntil(BooleanSupplier done) {
    for (int tries = 0; tries < 400; tries++) {
      if (done.getAsBoolean()) {
        return; // asked only once, because some things are true for a moment only
      }
      try {
        Thread.sleep(50);
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
      }
    }
    assertThat(done.getAsBoolean()).isTrue();
  }

  /** A phone or browser that is not signed in. */
  protected Api visitor() {
    return new Api(port);
  }

  protected static String newPhone() {
    return "+88017%08d".formatted(COUNT.incrementAndGet());
  }

  /** The code that an SMS to this number brings. */
  protected String phoneCode(String phone) {
    visitor().post("/auth/phone-code", "phone", phone).ok();
    return outbox.smsCode(phone);
  }

  /** As if the last code to this number or address was sent a minute earlier, so that the next one may go out. */
  protected void aMinuteLater(String sentTo) {
    db.update("update auth_codes set created_at = created_at - interval '61 seconds' where sent_to = ?", sentTo);
  }

  /** A new customer who has just signed up. */
  protected Person customer() {
    String phone = newPhone();
    String number = phone.substring(phone.length() - 5);
    String name = "Customer " + number;
    String email = "customer" + number + "@test.local";
    var api = visitor();
    var answer = api.post("/auth/register", "fullName", name, "phone", phone, "code", phoneCode(phone), "email", email,
        "password", PASSWORD, "language", "en").ok();
    return new Person(UUID.fromString(answer.text("$.user.id")), name, email, phone, api);
  }

  /** What the newest message with these words in its title is about. A tap on it opens the page that fits. */
  protected static String kindOf(Person person, String title) {
    List<Map<String, String>> all = person.api().get("/notifications").ok().read("$[*]['title','kind']");
    return all.stream().filter(message -> message.get("title").contains(title)).map(message -> message.get("kind")).findFirst()
        .orElseThrow(() -> new AssertionError("No message \"" + title + "\" for " + person.name()));
  }

  /** Only then e-mails about orders go there. */
  protected void confirmEmail(Person person) {
    db.update("update users set email_verified = true where id = ?", person.id());
  }

  /** A new member of the staff, signed in. */
  protected Person staff(UserRole role) {
    int number = COUNT.incrementAndGet();
    var user = new User();
    user.setFullName("Staff " + number + " " + role);
    user.setEmail("staff" + number + "@test.local");
    user.setEmailVerified(true);
    user.setPhone("+88018%08d".formatted(number));
    user.setPhoneVerified(true);
    user.setPasswordHash(passwords.encode(PASSWORD));
    user.setRole(role);
    user.setLanguage("en"); // so that the tests can read the messages
    user = users.save(user);
    return new Person(user.getId(), user.getFullName(), user.getEmail(), user.getPhone(), signedIn(user.getEmail(), PASSWORD));
  }

  /** A part of the town. The names are decided before the opening, so there are none in the files of the database. */
  protected UUID area(Person usualDeliveryMan, boolean served) {
    String name = "Area " + COUNT.incrementAndGet();
    return db.queryForObject("""
        insert into areas (name, name_bn, usual_delivery_man_id, is_active) values (?, ?, ?, ?) returning id""",
        UUID.class, name, name, usualDeliveryMan == null ? null : usualDeliveryMan.id(), served);
  }

  /** One more phone of somebody who has an account. */
  protected Api signedIn(String login, String password) {
    var api = visitor();
    api.post("/auth/login", "login", login, "password", password).ok();
    return api;
  }

  /** The tests share the days and windows. Only the last window is as full as in a small shop. The delivery costs something, and there is a same day. */
  private void makeRoom() {
    db.update("update time_windows set max_stops = case when id = 5 then 3 else 1000 end");
    db.update("""
        insert into shop_settings (version, delivery_charge, free_delivery_from, extra_trip_charge, credit_limit, credit_days, loss_factor,
          claim_hours, change_amount, default_piece_limit, bkash_number, shop_phone, delivery_charge_on, same_day_on, same_day_pieces, reason)
        select version + 1, delivery_charge, free_delivery_from, extra_trip_charge, credit_limit, credit_days, loss_factor,
          claim_hours, change_amount, 100000, '+8801700000000', '+8801700000001', true, true, 100000, 'Room for the tests'
        from shop_settings order by version desc limit 1""");
  }

  /** The people of the shop. The same ones for all tests. */
  protected Shop shop() {
    synchronized (ApiTest.class) {
      if (shop == null || shopPort != port) {
        shopPort = port;
        shop = new Shop(staff(UserRole.owner), staff(UserRole.operations_admin), staff(UserRole.accounts_admin),
            staff(UserRole.delivery_man), staff(UserRole.delivery_man), staff(UserRole.shift_lead),
            staff(UserRole.stain_expert), staff(UserRole.ironer), staff(UserRole.packer), null);
        shop = new Shop(shop.owner(), shop.operations(), shop.accounts(), shop.delivery(), shop.otherDelivery(), shop.shiftLead(),
            shop.stainExpert(), shop.ironer(), shop.packer(), area(shop.delivery(), true));
        makeRoom();
      }
      return shop;
    }
  }
}
