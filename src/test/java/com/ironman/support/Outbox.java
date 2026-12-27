package com.ironman.support;

import com.ironman.config.BrandingProperties;
import com.ironman.model.MessageKind;
import com.ironman.service.Bangla;
import com.ironman.service.EmailService;
import com.ironman.service.EmailTemplateService;
import com.ironman.service.PushService;
import com.ironman.service.SmsService;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.client.RestTemplate;

/**
 * Keeps the e-mails and SMS instead of sending them, so that a test can read what a person would get.
 * Passwords are hashed with less work than in the shop, because the tests make hundreds of accounts.
 */
@TestConfiguration
public class Outbox {
  private static final Pattern CODE = Pattern.compile("\\b\\d{6}\\b");
  private final List<Mail> mails = new CopyOnWriteArrayList<>();
  private final List<Sms> messages = new CopyOnWriteArrayList<>();
  private final Set<String> broken = ConcurrentHashMap.newKeySet();
  private final List<AppMessage> inTheApp = new CopyOnWriteArrayList<>();
  private final Set<UUID> haveTheApp = ConcurrentHashMap.newKeySet();
  private final Set<UUID> gone = ConcurrentHashMap.newKeySet();

  /** @param link what its button opens, or nothing */
  public record Mail(String to, String subject, String body, String link, byte[] attachment) {}

  public record Sms(String to, String text) {}

  public record AppMessage(UUID person, UUID id, MessageKind kind, String title, String body, UUID order) {}

  @Bean
  @Primary
  PasswordEncoder quickPasswords() {
    return new BCryptPasswordEncoder(4);
  }

  @Bean
  @Primary
  SmsService smsAreKept() {
    return new SmsService() {
      @Override
      public boolean works() {
        return true;
      }

      @Override
      public void send(String phone, String message) {
        if (broken.contains(phone)) {
          throw new IllegalStateException("The SMS company does not answer");
        }
        messages.add(new Sms(phone, message));
      }
    };
  }

  /** Like without Firebase, only a few people of one test have the app. */
  @Bean
  @Primary
  PushService appMessagesAreKept() {
    return new PushService() {
      @Override
      public boolean works() {
        return false;
      }

      @Override
      public boolean reaches(UUID person) {
        return haveTheApp.contains(person);
      }

      @Override
      public void send(UUID person, Message message) {
        if (message.order() != null && gone.remove(person)) { // news to everybody from another test must not use it up
          haveTheApp.remove(person);
          throw new NoPhoneException();
        }
        inTheApp.add(new AppMessage(person, message.id(), message.kind(), message.title(), message.body(), message.order()));
      }
    };
  }

  /** This person signs in with the app and allows messages. */
  public void hasTheApp(UUID person) {
    haveTheApp.add(person);
  }

  /** The app was deleted, and we do not know it yet. */
  public void deletesTheApp(UUID person) {
    gone.add(person);
  }

  /** Only about this order: the tests share one delivery man, and the office sends news to everybody. */
  public List<AppMessage> inTheAppOf(UUID person, UUID order) {
    return inTheApp.stream().filter(message -> message.person().equals(person) && order.equals(message.order())).toList();
  }

  @Bean
  @Primary
  EmailService emailsAreKept(EmailTemplateService templates, Bangla bangla, BrandingProperties branding, RestTemplate restTemplate) {
    return new EmailService(templates, bangla, branding, restTemplate) {
      @Override
      public boolean works() {
        return true;
      }

      @Override
      public void sendMessage(String to, String title, String body, String link, String language, String key) {
        keep(new Mail(to, title, body, link, null));
      }

      @Override
      public void sendHtml(String to, String subject, String html) {
        keep(new Mail(to, subject, html, null, null));
      }

      @Override
      public void sendWithAttachment(String to, String subject, String body, String language, String filename, byte[] attachment) {
        keep(new Mail(to, subject, body, null, attachment));
      }
    };
  }

  /** Like the real one, it does nothing for an account without an address. */
  private void keep(Mail mail) {
    if (mail.to() != null) {
      mails.add(mail);
    }
  }

  public List<Mail> to(String email) {
    return mails.stream().filter(mail -> mail.to().equalsIgnoreCase(email)).toList();
  }

  /** The newest e-mail to this address whose subject has these words. E-mails go out in the background, so it waits. */
  public Mail waitFor(String email, String words) {
    for (int tries = 0; tries < 100; tries++) {
      var found = to(email).stream().filter(mail -> mail.subject().contains(words)).toList();
      if (!found.isEmpty()) {
        return found.get(found.size() - 1);
      }
      try {
        Thread.sleep(50);
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
      }
    }
    throw new AssertionError("No e-mail with \"" + words + "\" for " + email + ", only " + to(email).stream().map(Mail::subject).toList());
  }

  public String code(String email, String words) {
    return codeIn(waitFor(email, words).subject());
  }

  /** From now on no SMS to this number goes through, or it does again. */
  public void breakSms(String phone, boolean isBroken) {
    if (isBroken) {
      broken.add(phone);
    } else {
      broken.remove(phone);
    }
  }

  /** Every SMS so far, to anybody. */
  public List<Sms> allSms() {
    return List.copyOf(messages);
  }

  public List<Sms> smsTo(String phone) {
    return messages.stream().filter(sms -> sms.to().equals(phone)).toList();
  }

  /** From the newest SMS to this number. */
  public String smsCode(String phone) {
    var all = smsTo(phone);
    if (all.isEmpty()) {
      throw new AssertionError("No SMS for " + phone);
    }
    return codeIn(all.get(all.size() - 1).text());
  }

  private static String codeIn(String text) {
    var code = CODE.matcher(text);
    if (!code.find()) {
      throw new AssertionError("No code in: " + text);
    }
    return code.group();
  }
}
