package com.ironman.service;

import com.ironman.model.MessageWay;
import com.ironman.model.OutboxMessage;
import com.ironman.model.UserRole;
import com.ironman.repository.OutboxMessageRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sends what waits in the list. It is woken as soon as a change with messages is saved, and a timer finds the rest.
 * Nothing is sent while a transaction is open, so a slow SMS company never holds up an order.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MessageSender {
  /** So few that all of them are tried before anybody else may take them. */
  private static final int TOGETHER = 5;

  /** A change with at least one message was saved. */
  record NewMessages() {}

  private record Letter(UUID id, UUID person, MessageWay way, String to, PushService.Message message, String link, String language, String key) {}

  private final OutboxMessageRepository messages;
  private final TransactionTemplate transaction;
  private final SmsService smsService;
  private final EmailService emailService;
  private final PushService pushService;
  private final NotificationService notificationService;
  private final Brand brand;
  private final ReentrantLock sending = new ReentrantLock();
  private volatile boolean more;

  @Async
  @TransactionalEventListener
  public void wake(NewMessages saved) {
    sendAll();
  }

  /** One at a time. Whoever comes in between only says that there is more. */
  @Scheduled(fixedDelayString = "PT10S")
  public void sendAll() {
    more = true;
    while (more && sending.tryLock()) {
      try {
        more = false;
        List<Letter> letters;
        do {
          letters = take();
          letters.forEach(this::send);
        } while (letters.size() == TOGETHER);
      } finally {
        sending.unlock();
      }
    }
  }

  /** Whether messages on this way really arrive. */
  public boolean isLive(MessageWay way) {
    return switch (way) {
      case sms -> smsService.works();
      case email -> emailService.works();
      case push -> pushService.works();
      case call -> true;
    };
  }

  private List<Letter> take() {
    return transaction.execute(work -> {
      Instant now = Instant.now();
      messages.dropWhatIsTooLate(now);
      List<OutboxMessage> ready = messages.findReady(now, Limit.of(TOGETHER));
      ready.forEach(message -> message.isTried(now));
      return ready.stream().map(this::letter).toList();
    });
  }

  private Letter letter(OutboxMessage message) {
    var order = message.getOrder();
    boolean own = order != null && order.getCustomer().getId().equals(message.getUser().getId());
    boolean customer = message.getUser().getRole() == UserRole.customer;
    // Customers see their order without signing in
    String link = own ? brand.website() + "/track?order=" + order.getOrderNumber() : customer ? null : notificationService.linkTo(message.getNotificationId());
    return new Letter(message.getId(), message.getUser().getId(), message.getWay(), message.getSendTo(),
        new PushService.Message(message.getTitle(), message.getBody(), message.getNotificationId(), message.getKind(), order == null ? null : order.getId(),
            customer ? null : notificationService.pieceOf(message.getNotificationId())),
        link, message.getUser().getLanguage(), message.getDedupeKey());
  }

  private void send(Letter letter) {
    String error = null;
    boolean noPhone = false;
    try {
      switch (letter.way()) {
        case sms -> smsService.send(letter.to(), letter.message().body());
        case email -> emailService.sendMessage(letter.to(), letter.message().title(), letter.message().body(), letter.link(), letter.language(), letter.key());
        case push -> pushService.send(letter.person(), letter.message());
        case call -> throw new IllegalStateException("People make the calls");
      }
    } catch (PushService.NoPhoneException ex) {
      noPhone = true;
      error = ex.getMessage();
    } catch (RuntimeException ex) {
      error = ex.getClass().getSimpleName() + (ex.getMessage() == null ? "" : ": " + ex.getMessage());
      // The log is no place for phone numbers, addresses and texts
      log.warn("Message {} was not sent: {}", letter.id(), ex.getClass().getSimpleName());
    }
    String problem = error == null ? null : error.substring(0, Math.min(error.length(), 300));
    boolean anotherWay = noPhone;
    transaction.executeWithoutResult(work -> messages.findById(letter.id()).ifPresent(message -> {
      if (anotherWay) {
        message.isReplaced(problem);
        notificationService.sendAnotherWay(message);
      } else if (problem == null) {
        message.isSent(isLive(letter.way()));
      } else {
        message.isNotSent(problem, Instant.now());
      }
    }));
  }
}
