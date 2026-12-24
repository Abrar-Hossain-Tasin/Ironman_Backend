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

  /**
   * Saved together with the change that it tells about. {@link MessageSender} sends it afterwards.
   *
   * @param order what it is about, or nothing
   * @param about the visit, payment or count that can be told only once. Nothing: this can happen again
   */
  @Transactional
  public void notifyUser(User user, MessageKind kind, LaundryOrder order, UUID about, String title, String body) {
    var notification = new Notification();
    notification.setUser(user);
    notification.setTitle(title);
    notification.setBody(body);
    notification.setType(kind.getBell());
    notification.setReferenceId(order == null ? null : order.getId());
    notificationRepository.save(notification);

    MessageWay way = wayTo(user, kind, order);
    if (way == null) {
      return;
    }
    boolean onlyText = way == MessageWay.sms || way == MessageWay.call;
    var message = new OutboxMessage();
    message.setUser(user);
    message.setOrder(order);
    message.setKind(kind);
    message.setWay(way);
    message.setSendTo(way == MessageWay.push ? null : way == MessageWay.email ? user.getEmail() : user.getPhone());
    message.setTitle(onlyText ? null : title);
    message.setBody(onlyText ? (way == MessageWay.sms ? branding.getName() + ": " : "") + title + ". " + body : body);
    message.setDedupeKey(kind + ":" + (about == null ? UUID.randomUUID() : about) + ":" + user.getId() + ":" + way);
    message.setDropAfter(kind.getUsefulFor() == null ? null : message.getCreatedAt().plus(kind.getUsefulFor()));
    outbox.save(message);
    events.publishEvent(new MessageSender.NewMessages());
  }

  /**
   * Customers get an SMS only for what they have to know at once, or a call if they want that. The rest comes by e-mail.
   * The people who work here get it in the app. As long as that does not exist, by e-mail if there is an address.
   */
  private static MessageWay wayTo(User user, MessageKind kind, LaundryOrder order) {
    boolean byPhone = user.getRole() == UserRole.customer && kind.isSms() && user.getPhone() != null;
    if (byPhone && order != null && wantsCalls(order)) {
      return kind == MessageKind.on_the_way ? null : MessageWay.call; // the delivery man calls when he is near
    }
    if (byPhone) {
      return MessageWay.sms;
    }
    if (user.getEmail() != null) {
      return MessageWay.email;
    }
    return user.getRole() == UserRole.customer ? null : MessageWay.push;
  }

  private static boolean wantsCalls(LaundryOrder order) {
    return order.visit(order.getPickedUpAt() == null ? StopKind.pickup : StopKind.delivery).getContactWay() == ContactWay.call;
  }

  @Transactional
  public void notifyAdmins(MessageKind kind, LaundryOrder order, UUID about, String title, String body) {
    notifyRoles(List.of(UserRole.operations_admin, UserRole.owner), kind, order, about, title, body);
  }

  /** About money that the accounts admin has to do something with. */
  @Transactional
  public void notifyAccounts(MessageKind kind, LaundryOrder order, UUID about, String title, String body) {
    notifyRoles(List.of(UserRole.accounts_admin, UserRole.owner), kind, order, about, title, body);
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

  public List<NotificationResponse> mine() {
    return notificationRepository
            .findByUserIdOrderByCreatedAtDesc(principalService.currentUser().getId())
            .stream().map(NotificationResponse::from).toList();
  }

  @Transactional
  public NotificationResponse markRead(UUID id) {
    User user = principalService.currentUser();
    Notification n = notificationRepository.findById(id)
            .filter(item -> item.getUser().getId().equals(user.getId()))
            .orElseThrow(() -> new NotFoundException("Notification not found"));
    n.setRead(true);
    return NotificationResponse.from(notificationRepository.save(n));
  }

  @Transactional
  public void markAllRead() {
    User user = principalService.currentUser();
    notificationRepository.findByUserIdOrderByCreatedAtDesc(user.getId())
            .forEach(n -> { n.setRead(true); notificationRepository.save(n); });
  }
}
