package com.ironman.service;

import com.ironman.config.NotFoundException;
import com.ironman.config.Right;
import com.ironman.dto.common.NotificationResponse;
import com.ironman.model.ContactWay;
import com.ironman.model.LaundryOrder;
import com.ironman.model.MessageKind;
import com.ironman.model.MessageWay;
import com.ironman.model.Notification;
import com.ironman.model.OutboxMessage;
import com.ironman.model.Piece;
import com.ironman.model.StopKind;
import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.repository.NotificationRepository;
import com.ironman.repository.OutboxMessageRepository;
import com.ironman.repository.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Tells people what happened: at the bell on the website, and on the one other way that fits the person. */
@Service
@RequiredArgsConstructor
public class NotificationService {

  /** The office and the shop hear of the same thing one after the other. */
  private static final Duration SAME_MOMENT = Duration.ofSeconds(10);

  private final NotificationRepository notificationRepository;
  private final OutboxMessageRepository outbox;
  private final UserRepository userRepository;
  private final PrincipalService principalService;
  private final RightsService rightsService;
  private final Brand brand;
  private final ApplicationEventPublisher events;
  private final PushService pushService;
  private final Bangla bangla;
  private final OwnerMessages ownerMessages;

  /**
   * Saved together with the change that it tells about, for the bell in both languages. {@link MessageSender} sends it afterwards
   * in the language of the person.
   *
   * @param order what it is about, or nothing
   * @param about the visit, payment or count that can be told only once. Nothing: this can happen again
   */
  @Transactional
  public void notifyUser(User user, MessageKind kind, LaundryOrder order, UUID about, String englishTitle, String englishBody) {
    notifyUser(user, null, kind, order, null, about, englishTitle, englishBody);
  }

  /** The same about a single piece: a tap opens this one, and not only the list. */
  @Transactional
  public void notifyUserOfPiece(User user, MessageKind kind, Piece piece, UUID about, String englishTitle, String englishBody) {
    notifyUser(user, null, kind, piece.getOrder(), piece, about, englishTitle, englishBody);
  }

  /** @param as "office" or "shop": who has work in both can hear two things about the same, one for each */
  private void notifyUser(User user, String as, MessageKind kind, LaundryOrder order, Piece piece, UUID about, String englishTitle, String englishBody) {
    boolean written = kind == MessageKind.news; // somebody has written it as it shall be read
    var notification = new Notification();
    notification.setUser(user);
    // Only the messages to customers have words of the office
    boolean customer = !written && user.getRole() == UserRole.customer;
    String title = written ? englishTitle : customer ? bangla.forCustomer("en", englishTitle) : bangla.in("en", englishTitle);
    String body = written ? englishBody : customer ? bangla.forCustomer("en", englishBody) : bangla.in("en", englishBody);
    notification.setTitle(title);
    notification.setBody(body);
    if (!written) {
      notification.setTitleBn(customer ? bangla.forCustomer("bn", englishTitle) : bangla.in("bn", englishTitle));
      notification.setBodyBn(customer ? bangla.forCustomer("bn", englishBody) : bangla.in("bn", englishBody));
    }
    notification.setType(kind.getBell());
    notification.setKind(kind);
    notification.setReferenceId(order == null ? null : order.getId());
    notification.setPieceId(piece == null ? null : piece.getId());
    notificationRepository.save(notification);

    boolean english = written || "en".equals(user.getLanguage());
    write(user, kind, order, notification.getId(), kind + ":" + (about == null ? UUID.randomUUID() : about) + (as == null ? "" : ":" + as) + ":" + user.getId(),
        english ? title : notification.getTitleBn(), english ? body : notification.getBodyBn(),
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
    message.setBody(way == MessageWay.sms ? brand.name(user.getLanguage()) + ": " + text.replace('–', '-') : text);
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
    if (kind == MessageKind.booked && order != null && order.isBookedInACallFor(user) && !pushService.reaches(user.getId())) {
      // Nobody calls about it: the customer was on the phone when it was booked
      return switch (order.getSettings().getPhoneOrderCopy()) {
        case sms -> user.getPhone() == null ? null : MessageWay.sms;
        case email -> user.getEmail() != null && user.isEmailVerified() ? MessageWay.email : null;
        case none -> null;
      };
    }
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
    notifyWhoDo("office", true, Set.of(kind == MessageKind.complaint ? Right.CLAIMS : Right.PLAN_WORK), kind, order, null, about, title, body);
  }

  /** The people who decide about single pieces in the shop. */
  @Transactional
  public void notifyShop(MessageKind kind, LaundryOrder order, UUID about, String title, String body) {
    notifyWhoDo("shop", false, Set.of(Right.LEAD_SHOP, Right.CONDITION), kind, order, null, about, title, body);
  }

  @Transactional
  public void notifyShop(MessageKind kind, Piece piece, UUID about, String title, String body) {
    notifyWhoDo("shop", false, Set.of(Right.LEAD_SHOP, Right.CONDITION), kind, piece.getOrder(), piece, about, title, body);
  }

  /** What the work of the day has to be planned for. */
  @Transactional
  public void notifyShiftLeads(MessageKind kind, LaundryOrder order, UUID about, String title, String body) {
    notifyWhoDo("lead", false, Set.of(Right.LEAD_SHOP), kind, order, null, about, title, body);
  }

  @Transactional
  public void notifyShiftLeads(MessageKind kind, Piece piece, UUID about, String title, String body) {
    notifyWhoDo("lead", false, Set.of(Right.LEAD_SHOP), kind, piece.getOrder(), piece, about, title, body);
  }

  /** About money that somebody in the office has to do something with. */
  @Transactional
  public void notifyAccounts(MessageKind kind, LaundryOrder order, UUID about, String title, String body) {
    Right right = switch (kind) {
      case cash -> Right.CASH;
      case give_back -> Right.REFUNDS;
      case staff_pay -> Right.EXPENSES;
      default -> Right.CHECK_PAYMENTS;
    };
    notifyWhoDo("accounts", true, Set.of(right), kind, order, null, about, title, body);
  }

  /** Something that the owner decides, or somebody to whom the owner gave this. */
  @Transactional
  public void notifyOwner(MessageKind kind, LaundryOrder order, UUID about, String title, String body) {
    Set<Right> rights = switch (kind) {
      case decide -> Set.of(Right.DECIDE);
      case pay_later -> Set.of(Right.PAY_LATER);
      default -> Set.of();
    };
    notifyWhoDo("owner", true, rights, kind, order, null, about, title, body);
  }

  /**
   * Everybody whose work it is. Who has several roles gets the same words only once. In a small shop nobody may have this work, for example no shift lead: then the owner gets it.
   *
   * An owner can leave out kinds of messages, but only what somebody else hears: nothing may stay unheard.
   *
   * @param as           the name of this group
   * @param alsoTheOwner in any case
   */
  private void notifyWhoDo(String as, boolean alsoTheOwner, Set<Right> rights, MessageKind kind, LaundryOrder order, Piece piece, UUID about, String title, String body) {
    var staff = rightsService.staff().stream().filter(worker -> worker.user().isActive()).toList();
    var their = staff.stream().filter(worker -> rights.stream().anyMatch(worker::does)).map(RightsService.Worker::user).toList();
    boolean owners = alsoTheOwner || their.isEmpty();
    boolean othersHear = their.stream().anyMatch(user -> user.getRole() != UserRole.owner);
    Set<UUID> knowIt = order == null ? Set.of() : notificationRepository.findWhoGot(order.getId(), bangla.in("en", title), bangla.in("en", body), Instant.now().minus(SAME_MOMENT));
    staff.stream().map(RightsService.Worker::user).filter(user -> their.contains(user) || owners && user.getRole() == UserRole.owner)
        .filter(user -> !othersHear || user.getRole() != UserRole.owner || ownerMessages.wants(user.getId(), kind))
        .filter(user -> !knowIt.contains(user.getId())).forEach(user -> notifyUser(user, as, kind, order, piece, about, title, body));
  }

  void passwordChanged(User user) {
    notifyUser(user, MessageKind.account, null, null, "Your password was changed", "If this was not you, please call the shop at once.");
  }

  /**
   * Send a one-off broadcast to every active user, or only to the people with one role: "customer", "ironer",
   * or the id of a role that the owner made. Used by the admin broadcasts UI for system announcements
   * (e.g. service notices, promo launches). Returns the recipient count.
   */
  @Transactional
  public int broadcast(String title, String body, String role) {
    List<User> recipients = role == null ? userRepository.findAll()
        : UserRole.customer.name().equals(role) ? userRepository.findByRole(UserRole.customer)
        : rightsService.staff().stream().filter(worker -> worker.roles().stream().anyMatch(one -> one.key().equals(role))).map(RightsService.Worker::user).toList();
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
    String website = brand.website();
    return notification == null || website == null || website.isBlank() ? null : website + "/notifications?open=" + notification;
  }

  /** The single piece that this message is about, or nothing. */
  UUID pieceOf(UUID notification) {
    return notification == null ? null : notificationRepository.findById(notification).map(Notification::getPieceId).orElse(null);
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
