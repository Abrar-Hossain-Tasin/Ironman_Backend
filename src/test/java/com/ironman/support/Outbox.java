package com.ironman.support;

import com.ironman.config.BrandingProperties;
import com.ironman.service.EmailService;
import com.ironman.service.EmailTemplateService;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.web.client.RestTemplate;

/** Keeps the e-mails instead of sending them, so that a test can read the code that a person would get. */
@TestConfiguration
public class Outbox {
  private static final Pattern CODE = Pattern.compile("\\b\\d{6}\\b");
  private final List<Mail> mails = new CopyOnWriteArrayList<>();

  public record Mail(String to, String subject, String body, byte[] attachment) {}

  @Bean
  @Primary
  EmailService emailsAreKept(EmailTemplateService templates, BrandingProperties branding, RestTemplate restTemplate) {
    return new EmailService(templates, branding, restTemplate) {
      @Override
      public void send(String to, String subject, String body) {
        mails.add(new Mail(to, subject, body, null));
      }

      @Override
      public void sendHtml(String to, String subject, String html) {
        mails.add(new Mail(to, subject, html, null));
      }

      @Override
      public void sendWithAttachment(String to, String subject, String body, String filename, byte[] attachment,
                                     String contentType) {
        mails.add(new Mail(to, subject, body, attachment));
      }
    };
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
    var code = CODE.matcher(waitFor(email, words).subject());
    if (!code.find()) {
      throw new AssertionError("No code in the subject");
    }
    return code.group();
  }
}
