package com.ironman.service;

import com.ironman.config.BrandingProperties;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

/**
 * Sends e-mails with Resend (https://resend.com), over HTTPS and not SMTP, because Render and others block the SMTP ports.
 * Switched off (app.mail.enabled=false) it sends nothing. Messages about orders come from {@link MessageSender}, which
 * tries again when it did not work. Codes and receipts go out directly.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailService {

  private static final String RESEND_API = "https://api.resend.com/emails";

  private final EmailTemplateService templates;
  private final BrandingProperties branding;
  private final RestTemplate restTemplate;

  @Value("${app.mail.from:noreply@ironman-laundry.com}")
  private String fromAddress;

  @Value("${app.mail.api-key:}")
  private String apiKey;

  @Value("${app.mail.enabled:false}")
  private boolean mailEnabled;

  /** Whether an e-mail would arrive. */
  public boolean works() {
    return mailEnabled && apiKey != null && !apiKey.isBlank();
  }

  /**
   * A message from the list. Ends with an exception if it was not taken.
   *
   * @param link the page of the order, or nothing
   * @param key  the same for every try, so that Resend sends it only once
   */
  public void sendMessage(String to, String title, String body, String link, String key) {
    post(to, title, templates.message(title, body, link), key, null, null);
  }

  @Async
  public void sendWithAttachment(String to, String subject, String body, String filename, byte[] attachment, String contentType) {
    inBackground(subject, () -> post(to, subject, templates.message(subject, body, null), null, filename, attachment));
  }

  @Async
  public void sendHtml(String to, String subject, String html) {
    inBackground(subject, () -> post(to, subject, html, null, null, null));
  }

  private void inBackground(String subject, Runnable sending) {
    try {
      sending.run();
    } catch (RuntimeException ex) {
      log.error("Email failed: {}: {}", forLog(subject), forLog(ex.getMessage()));
    }
  }

  private void post(String to, String subject, String html, String key, String filename, byte[] attachment) {
    if (to == null || to.isBlank()) {
      return; // many accounts have only a phone number
    }
    if (!works()) {
      log.info("E-mail not sent, it is not switched on: {}", forLog(subject));
      return;
    }
    var headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    headers.setBearerAuth(apiKey);
    if (key != null) {
      headers.set("Idempotency-Key", key);
    }
    var payload = new HashMap<String, Object>();
    payload.put("from", branding.getName() + " <" + fromAddress + ">");
    payload.put("to", List.of(to));
    payload.put("subject", subject);
    payload.put("html", html);
    payload.put("text", templates.toPlainText(html));
    if (attachment != null && filename != null) {
      payload.put("attachments", List.of(Map.of("filename", filename, "content", Base64.getEncoder().encodeToString(attachment))));
    }
    restTemplate.postForObject(RESEND_API, new HttpEntity<>(payload, headers), Map.class);
    log.info("Email sent: {}", forLog(subject));
  }

  // ─── Codes ───────────────────────────────────────────────────────────────

  public void sendOtpVerification(String to, String name, String code, int expiryMinutes) {
    String intro = "Hi " + escape(name) + ", use the verification code below to confirm your email "
        + "address. The code expires in " + expiryMinutes + " minutes.";
    String inner = templates.codeBox(code, "This code expires in " + expiryMinutes + " minutes")
        + "<p style=\"margin:14px 0 0 0;font:400 13px/1.6 'Helvetica Neue',Arial,sans-serif;color:#6b7280;\">"
        + "If you didn't try to sign up or sign in, you can safely ignore this email.</p>";
    sendHtml(to, "Verify your email — code " + code,
        templates.wrap("Confirm your email", intro, inner));
  }

  public void sendPasswordReset(String to, String name, String code, int expiryMinutes) {
    String intro = "Hi " + escape(name) + ", we received a request to reset your password. "
        + "Use the code below to choose a new one. It expires in " + expiryMinutes + " minutes.";
    String inner = templates.codeBox(code, "Enter this code in the password-reset screen")
        + "<p style=\"margin:14px 0 0 0;font:400 13px/1.6 'Helvetica Neue',Arial,sans-serif;color:#6b7280;\">"
        + "If you didn't request a password reset, ignore this email — your password stays the same.</p>";
    sendHtml(to, "Reset your password — code " + code,
        templates.wrap("Reset your password", intro, inner));
  }

  // ─── helpers ─────────────────────────────────────────────────────────────

  private static String escape(String value) {
    if (value == null) return "";
    return value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;");
  }

  /** The log is no place for e-mail addresses, or for the six digits of a sign-in code. */
  static String forLog(String text) {
    return text == null ? "" : text
        .replaceAll("[\\w.+-]+@[\\w.-]+", "(address)")
        .replaceAll("\\b\\d{6}\\b", "(code)");
  }
}
