package com.ironman.service;

import com.ironman.config.BrandingProperties;
import com.ironman.config.NotFoundException;
import com.ironman.dto.common.NotificationResponse;
import com.ironman.model.ContactWay;
import com.ironman.model.LaundryOrder;
import com.ironman.model.MessageKind;
import com.ironman.model.MessageWay;
import com.ironman.model.Notification;
import com.ironman.model.OutboxMessage;
import com.ironman.model.StopKind;
import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.repository.NotificationRepository;
import com.ironman.repository.OutboxMessageRepository;
import com.ironman.repository.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Tells people what happened: at the bell on the website, and on the one other way that fits the person. */
@Service
@RequiredArgsConstructor
public class NotificationService {

  private final NotificationRepository notificationRepository;
  private final OutboxMessageRepository outbox;
  private final UserRepository userRepository;
  private final PrincipalService principalService;
  private final BrandingProperties branding;
  private final ApplicationEventPublisher events;
  private final PushService pushService;
  private final Bangla bangla;

  /**
   * Saved together with the change that it tells about, for the bell in both languages. {@link MessageSender} sends it afterwards
   * in the language of the person.
   *
   * @param order what it is about, or nothing
   * @param about the visit, payment or count that can be told only once. Nothing: this can happen again
   */
  @Transactional
  public void notifyUser(User user, MessageKind kind, LaundryOrder order, UUID about, String englishTitle, String englishBody) {
    boolean written = kind == MessageKind.news; // somebody has written it as it shall be read
    var notification = new Notification();
    notification.setUser(user);
    notification.setTitle(englishTitle);
    notification.setBody(englishBody);
    if (!written) {
      notification.setTitleBn(bangla.in("bn", englishTitle));
      notification.setBodyBn(bangla.in("bn", englishBody));
    }
    notification.setType(kind.getBell());
    notification.setKind(kind);
    notification.setReferenceId(order == null ? null : order.getId());
    notificationRepository.save(notification);

    boolean english = written || "en".equals(user.getLanguage());
    write(user, kind, order, notification.getId(), kind + ":" + (about == null ? UUID.randomUUID() : about) + ":" + user.getId(),
        english ? englishTitle : notification.getTitleBn(), english ? englishBody : notification.getBodyBn(),
        kind.getUsefulFor() == null ? null : Instant.now().plus(kind.getUsefulFor()));
  }

  /** The customer of this order has read something of this kind since then. */
  @Transactional(readOnly = true)
  public boolean wasTold(LaundryOrder order, MessageKind kind, Instant since) {
    return notificationRepository.existsByReferenceIdAndUserIdAndKindAndCreatedAtGreaterThanEqual(order.getId(), order.getCustomer().getId(), kind, since);
  }

  /** The app is not on any phone of this person any more, so the same message goes like to everybody without the app. */
  void sendAnotherWay(OutboxMessage old) {
    String key = old.getDedupeKey();
    write(old.getUser(), old.getKind(), old.getOrder(), old.getNotificationId(), key.substring(0, key.lastIndexOf(':')), old.getTitle(), old.getBody(), old.getDropAfter());
  }

  private void write(User user, MessageKind kind, LaundryOrder order, UUID notification, String key, String title, String body, Instant dropAfter) {
    MessageWay way = wayTo(user, kind, order);
    if (way == null) {
      return;
    }
    boolean onlyText = way == MessageWay.sms || way == MessageWay.call;
    var message = new OutboxMessage();
    message.setUser(user);
    message.setOrder(order);
    message.setNotificationId(notification);
    message.setKind(kind);
    message.setWay(way);
    message.setSendTo(way == MessageWay.push ? null : way == MessageWay.email ? user.getEmail() : user.getPhone());
    message.setTitle(onlyText ? null : title);
    String text = onlyText ? title + (title.endsWith("?") ? " " : "en".equals(user.getLanguage()) ? ". " : "। ") + body : body;
    // One long dash makes an English SMS twice as long, and it is paid by its length
    message.setBody(way == MessageWay.sms ? branding.getName() + ": " + text.replace('–', '-') : text);
    message.setDedupeKey(key + ":" + way);
    message.setDropAfter(dropAfter);
    outbox.save(message);
    events.publishEvent(new MessageSender.NewMessages());
  }

  /**
   * Who has the app gets it there, and it costs nothing. Customers without it get an SMS only for what they have to know at
   * once, or a call if they want that. The rest comes by e-mail.
   */
  private MessageWay wayTo(User user, MessageKind kind, LaundryOrder order) {
    boolean byPhone = user.getRole() == UserRole.customer && kind.isSms() && user.getPhone() != null;
    if (byPhone && order != null && wantsCalls(order)) {
      return kind == MessageKind.on_the_way ? null : MessageWay.call; // the delivery man calls when he is near
    }
    // Who has stolen a password reads the messages in the app too
    boolean aboutTheAccount = kind == MessageKind.account && user.getEmail() != null;
    // Somebody can have typed a wrong address, and orders are nobody else's business
    boolean mail = user.getEmail() != null && (user.isEmailVerified() || kind == MessageKind.account);
    if (!aboutTheAccount && pushService.reaches(user.getId())) {
      return MessageWay.push;
    }
    if (byPhone) {
      return MessageWay.sms;
    }
    if (mail && kind != MessageKind.near) {
      return MessageWay.email;
    }
    // Without Firebase the test sender takes it, so that the office can read what would go out
    return user.getRole() == UserRole.customer || pushService.works() ? null : MessageWay.push;
  }

  private static boolean wantsCalls(LaundryOrder order) {
    return order.visit(order.getPickedUpAt() == null ? StopKind.pickup : StopKind.delivery).getContactWay() == ContactWay.call;
  }

  @Transactional
  public void notifyAdmins(MessageKind kind, LaundryOrder order, UUID about, String title, String body) {
    notifyRoles(List.of(UserRole.operations_admin, UserRole.owner), kind, order, about, title, body);
  }

  /** The people who decide about single pieces in the shop. */
  @Transactional
  public void notifyShop(MessageKind kind, LaundryOrder order, UUID about, String title, String body) {
    notifyRoles(List.of(UserRole.shift_lead, UserRole.stain_expert), kind, order, about, title, body);
  }

  /** What the work of the day has to be planned for. */
  @Transactional
  public void notifyShiftLeads(MessageKind kind, LaundryOrder order, UUID about, String title, String body) {
    notifyRoles(List.of(UserRole.shift_lead), kind, order, about, title, body);
  }

  /** About money that the accounts admin has to do something with. */
  @Transactional
  public void notifyAccounts(MessageKind kind, LaundryOrder order, UUID about, String title, String body) {
    notifyRoles(List.of(UserRole.accounts_admin, UserRole.owner), kind, order, about, title, body);
  }

  /** Something that only the owner decides. */
  @Transactional
  public void notifyOwner(MessageKind kind, LaundryOrder order, UUID about, String title, String body) {
    notifyRoles(List.of(UserRole.owner), kind, order, about, title, body);
  }

  private void notifyRoles(List<UserRole> roles, MessageKind kind, LaundryOrder order, UUID about, String title, String body) {
    userRepository.findByRoleInOrderByFullName(roles).stream()
        .filter(User::isActive)
        .forEach(admin -> notifyUser(admin, kind, order, about, title, body));
  }

  void passwordChanged(User user) {
    notifyUser(user, MessageKind.account, null, null, "Your password was changed", "If this was not you, please call the shop at once.");
  }

  /**
   * Send a one-off broadcast to every active user, optionally filtered to a
   * single role. Used by the admin broadcasts UI for system announcements
   * (e.g. service notices, promo launches). Returns the recipient count.
   */
  @Transactional
  public int broadcast(String title, String body, UserRole role) {
    var recipients = role == null
            ? userRepository.findAll()
            : userRepository.findByRole(role);
    int count = 0;
    for (User user : recipients) {
      if (!user.isActive()) continue;
      notifyUser(user, MessageKind.news, null, null, title, body);
      count++;
    }
    return count;
  }

  /**
   * This message on the website, which then opens the page that fits. The website knows its own pages, so nothing about them stands here.
   *
   * @return nothing, if the address of the website is not set
   */
  String linkTo(UUID notification) {
    String website = branding.getWebsite();
    return notification == null || website == null || website.isBlank() ? null : website + "/notifications?open=" + notification;
  }

  public List<NotificationResponse> mine(String language) {
    User user = principalService.currentUser();
    String wanted = language == null ? user.getLanguage() : language;
    return notificationRepository.findByUserIdOrderByCreatedAtDesc(user.getId()).stream()
        .map(notification -> NotificationResponse.from(notification, linkTo(notification.getId()), wanted)).toList();
  }

  @Transactional
  public NotificationResponse markRead(UUID id) {
    User user = principalService.currentUser();
    Notification n = notificationRepository.findById(id)
            .filter(item -> item.getUser().getId().equals(user.getId()))
            .orElseThrow(() -> new NotFoundException("Notification not found"));
    n.setRead(true);
    return NotificationResponse.from(notificationRepository.save(n), linkTo(id), user.getLanguage());
  }

  @Transactional
  public void markAllRead() {
    User user = principalService.currentUser();
    notificationRepository.findByUserIdOrderByCreatedAtDesc(user.getId())
            .forEach(n -> { n.setRead(true); notificationRepository.save(n); });
  }
}
