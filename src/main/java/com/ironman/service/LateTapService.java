package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.DatabaseRules;
import com.ironman.config.KeptTapException;
import com.ironman.config.NotFoundException;
import com.ironman.dto.delivery.DoorStopResponse;
import com.ironman.dto.delivery.HandoverRequest;
import com.ironman.dto.delivery.Tap;
import com.ironman.model.MessageKind;
import com.ironman.model.PhoneAction;
import com.ironman.model.Stop;
import com.ironman.model.ToCheck;
import com.ironman.model.User;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.PhoneActionRepository;
import com.ironman.repository.StopRepository;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Taps that a phone kept while it had no internet. What was done at a door cannot be undone by us, so such a tap is never
 * thrown away: it does its work, or it stands on the list of the office with everything that was typed. Cash is written
 * down in any case, on the name of the delivery man who has it.
 */
@Service
@RequiredArgsConstructor
public class LateTapService {
  /** Nothing has happened at the door yet. If it comes too late, nobody has to do anything about it. */
  private static final Set<String> ON_THE_WAY = Set.of("on_my_way", "arrived", "one_step_back");

  private final PhoneActionRepository actions;
  private final PhoneActionService phoneActions;
  private final StopRepository stopRepository;
  private final LaundryOrderRepository orderRepository;
  private final StopService stopService;
  private final PaymentService paymentService;
  private final PrincipalService principalService;
  private final HistoryService historyService;
  private final NotificationService notificationService;
  private final TransactionTemplate transaction;

  /** Does the work of a tap. If it is a late one and does not fit any more, it is kept for the office. */
  public DoorStopResponse take(String action, UUID stopId, Tap tap, Object request, Supplier<DoorStopResponse> work) {
    if (!tap.cameLate()) {
      return work.get();
    }
    try {
      return transaction.execute(status -> {
        // He was there before the office gave the visit to somebody else
        stopService.takeBack(stopId, principalService.currentUser(), tap.when());
        return work.get();
      });
    } catch (RuntimeException refused) {
      String reason = refused instanceof BadRequestException || refused instanceof NotFoundException ? refused.getMessage()
          : DatabaseRules.isRefusal(refused) ? DatabaseRules.meaning(refused).orElse("This does not fit to what is saved for the order.") : null;
      if (reason == null) {
        throw refused; // for example no database: the phone tries again
      }
      throw transaction.execute(status -> keep(action, stopId, tap, request, reason, DatabaseRules.broken(refused).orElse(null)));
    }
  }

  /** @return what the delivery man reads */
  private KeptTapException keep(String action, UUID stopId, Tap tap, Object request, String refusal, String brokenRule) {
    User me = principalService.currentUser();
    stopRepository.findOrdersOf(List.of(stopId)).forEach(orderRepository::findForUpdate);
    Stop stop = stopRepository.findById(stopId).orElse(null);
    var before = actions.findById(tap.id());
    if (before.isPresent()) {
      return new KeptTapException(before.get().reason(), before.get().rule()); // the same tap, sent twice at the same moment
    }
    boolean mine = stop != null && stop.getDeliveryMan() != null && stop.getDeliveryMan().getId().equals(me.getId());
    boolean moved = stop != null && !mine && stopService.lostAt(stop, me).isPresent();
    String reason = moved ? "This visit was given to somebody else before." : refusal;
    String rule = moved ? null : brokenRule;
    if (stop != null && !mine && !moved) {
      stop = null; // never his: the order of a stranger gets no entry from him
    }
    PhoneAction refused = PhoneAction.refused(tap.id(), me, action, stop, tap.when(), moved ? ToCheck.stop_was_moved : ToCheck.not_possible,
        phoneActions.fields(request), reason, rule);
    boolean onlyOnTheWay = ON_THE_WAY.contains(action);
    if (onlyOnTheWay) {
      refused.settle(me, "Nothing to do: no clothes and no money changed hands");
    }
    actions.save(refused);
    if (stop == null || onlyOnTheWay) {
      return new KeptTapException(reason, rule);
    }
    String cash = "";
    if (request instanceof HandoverRequest handover && handover.cash() != null && handover.cash().signum() > 0) {
      paymentService.cashToCheck(stop, handover.cash(), handover.receivedBy(), tap.when(), reason);
      cash = " He has " + MoneyService.text(handover.cash()) + " in cash.";
    }
    notificationService.notifyAdmins(MessageKind.late_tap, stop.getOrder(), tap.id(), "Please look: " + stop.getOrder().getOrderNumber(),
        me.getFullName() + " did something without internet that did not fit any more: " + words(action) + "." + cash);
    return new KeptTapException(reason, rule);
  }

  static String words(String action) {
    return switch (action) {
      case "on_my_way" -> "on the way";
      case "arrived" -> "at the door";
      case "one_step_back" -> "one step back";
      case "nobody_home" -> "nobody home";
      case "door_count" -> "clothes collected";
      case "handover" -> "parcel handed over";
      case "not_paid" -> "not paid, parcel back";
      default -> action;
    };
  }

  /** Somebody has talked to the delivery man or the customer, and says what came out. */
  @Transactional
  public void settle(UUID id, String note) {
    PhoneAction tap = actions.findById(id).filter(found -> found.getToCheck() != null)
        .orElseThrow(() -> new NotFoundException("Entry not found"));
    if (tap.getSettledAt() != null) {
      throw new BadRequestException("Somebody has settled this already.");
    }
    tap.settle(principalService.currentUser(), note.trim());
    if (tap.getStop() == null) {
      historyService.changed("account", tap.getUser().getId(), "late_tap_settled", null, words(tap.getAction()), note.trim());
    } else {
      historyService.orderChanged(tap.getOrder().getId(), "stop", tap.getStop().getId(), "late_tap_settled", null, words(tap.getAction()), note.trim());
    }
  }

}
