package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.config.Right;
import com.ironman.config.ShopTime;
import com.ironman.dto.order.GiveStopsRequest;
import com.ironman.dto.order.OpenDayResponse;
import com.ironman.dto.order.PlanResponse;
import com.ironman.model.ChangeLogEntry;
import com.ironman.model.LaundryOrder;
import com.ironman.model.MessageKind;
import com.ironman.model.OrderStatus;
import com.ironman.model.Stop;
import com.ironman.model.StopKind;
import com.ironman.model.StopState;
import com.ironman.model.User;
import com.ironman.repository.ChangeLogRepository;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.StopRepository;
import com.ironman.repository.UserRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The visits to the doors: who goes where and when. */
@Service
@RequiredArgsConstructor
public class StopService {
  /** From this time on a delivery man looks at the list of the next day, and every change is one message. */
  static final LocalTime LIST_IS_OUT = LocalTime.of(18, 0);
  private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH);

  private final PrincipalService principalService;
  private final LaundryOrderRepository orderRepository;
  private final StopRepository stopRepository;
  private final UserRepository userRepository;
  private final RightsService rightsService;
  private final OrderSteps orderSteps;
  private final HistoryService historyService;
  private final ChangeLogRepository changes;
  private final PhoneService phoneService;
  private final NotificationService notificationService;

  // ── The page of the office ───────────────────────────────────────────────────

  /** So that nobody finds out on the morning of the day. */
  @Transactional(readOnly = true)
  public List<OpenDayResponse> withoutAMan() {
    return stopRepository.findDaysWithoutAMan(ShopTime.today());
  }

  @Transactional(readOnly = true)
  public PlanResponse plan(LocalDate day) {
    LocalDate shown = day == null ? ShopTime.today() : day;
    List<User> men = rightsService.whoDo(Right.DELIVER);
    var heard = phoneService.lastHeardFrom(men.stream().map(User::getId).toList());
    return new PlanResponse(shown,
        stopRepository.findOfDay(shown).stream().map(PlanResponse.Row::from).toList(),
        stopRepository.findLeftOver(ShopTime.today(), StopState.NOT_FINISHED).stream().map(PlanResponse.Row::from).toList(),
        men.stream().map(man -> new PlanResponse.Person(man.getId(), man.getFullName(),
            heard.containsKey(man.getId()) ? heard.get(man.getId()).getLastUsedAt() : null)).toList());
  }

  /** Gives visits to a delivery man. Whoever had them does not have them any more, and both get one message. */
  @Transactional
  public void give(GiveStopsRequest request) {
    User who = principalService.currentUser();
    User man = userRepository.findById(request.deliveryManId())
        .filter(user -> rightsService.does(user, Right.DELIVER))
        .orElseThrow(() -> new BadRequestException("Please choose a delivery man whose account is switched on."));
    // The orders are locked first, always in the same order
    List<LaundryOrder> orders = stopRepository.findOrdersOf(request.stopIds()).stream()
        .map(id -> orderRepository.findForUpdate(id).orElseThrow()).toList();
    List<Stop> stops = stopRepository.findAllById(request.stopIds());
    if (stops.size() != request.stopIds().stream().distinct().count()) {
      throw new NotFoundException("Visit not found");
    }

    var given = new ArrayList<Stop>();
    Map<UUID, User> losers = new LinkedHashMap<>();
    Map<UUID, List<Stop>> lost = new HashMap<>();
    for (Stop stop : stops) {
      User before = stop.getDeliveryMan();
      if (isSame(man, before)) {
        continue;
      }
      LaundryOrder order = stop.getOrder();
      if (!StopState.NOT_FINISHED.contains(stop.getState())) {
        throw new BadRequestException("The visit of " + order.getOrderNumber() + " is already over.");
      }
      if (order.hasLeftWith(stop)) {
        throw new BadRequestException("The parcel of " + order.getOrderNumber() + " is with " + before.getFullName()
            + ". It has to come back to the shop first.");
      }
      stop.setDeliveryMan(man);
      stop.setState(StopState.planned);
      stop.setOnTheWayAt(null);
      stop.setArrivedAt(null);
      showInOrder(stop, who);
      historyService.orderChanged(order.getId(), "stop", stop.getId(), "delivery_man",
          before == null ? null : before.getFullName(), man.getFullName(), request.reason().trim());
      given.add(stop);
      if (before != null) {
        losers.put(before.getId(), before);
        lost.computeIfAbsent(before.getId(), any -> new ArrayList<>()).add(stop);
      }
    }
    if (given.isEmpty()) {
      throw new BadRequestException(man.getFullName() + " already has " + (orders.size() == 1 ? "this visit." : "these visits."));
    }
    tell(man, News.YOURS, given, null);
    losers.forEach((id, before) -> tell(before, News.NOT_YOURS, lost.get(id), null));
    // About the way back they hear the evening before, from DeliveryNews
    given.stream().filter(stop -> stop.getKind() == StopKind.pickup).forEach(stop -> notificationService.notifyUser(stop.getOrder().getCustomer(),
        MessageKind.pickup_planned, stop.getOrder(), null, "We collect your clothes: " + stop.getOrder().getOrderNumber(), visitText(stop) + "."));
  }

  /**
   * He does not come any more. His visits go back to the office, and no customer waits for somebody who is not there.
   * A visit stays his while he has its parcel: that has to come back to the shop first.
   */
  @Transactional
  public void takeEverythingFrom(User man, String reason) {
    List<UUID> his = stopRepository.findIdsByDeliveryManIdAndStateIn(man.getId(), StopState.NOT_FINISHED);
    if (his.isEmpty()) {
      return;
    }
    User who = principalService.currentUser();
    stopRepository.findOrdersOf(his).forEach(id -> orderRepository.findForUpdate(id).orElseThrow());
    var free = new ArrayList<Stop>();
    var stillWithHim = new ArrayList<Stop>();
    for (Stop stop : stopRepository.findAllById(his)) {
      if (!StopState.NOT_FINISHED.contains(stop.getState())) {
        continue;
      }
      if (stop.getOrder().hasLeftWith(stop)) {
        stillWithHim.add(stop);
        continue;
      }
      stop.setDeliveryMan(null);
      stop.setState(StopState.open);
      stop.setOnTheWayAt(null);
      stop.setArrivedAt(null);
      showInOrder(stop, who);
      historyService.orderChanged(stop.getOrder().getId(), "stop", stop.getId(), "delivery_man", man.getFullName(), null, reason.trim());
      free.add(stop);
    }
    var news = new ArrayList<String>();
    free.stream().sorted(Comparator.comparing(Stop::getDay)).forEach(stop -> news.add(
        (stop.getKind() == StopKind.pickup ? "Pickup " : "Delivery ") + stop.getOrder().getOrderNumber() + ", " + timeOf(stop)));
    stillWithHim.forEach(stop -> news.add("The parcel of " + stop.getOrder().getOrderNumber() + " is still with him. It has to come back to the shop first."));
    notificationService.notifyAdmins(MessageKind.visits, null, null, man.getFullName() + " does not come any more: "
        + (his.size() == 1 ? "1 visit needs somebody else" : his.size() + " visits need somebody else"), String.join("\n", news));
  }

  // ── Used by phones without internet ──────────────────────────────────────────

  /** Since when he does not have this visit any more. Empty, if he never had it. */
  @Transactional(readOnly = true)
  public Optional<Instant> lostAt(Stop stop, User man) {
    return changes.findFirstBySubjectAndSubjectIdAndWhatAndOldValueOrderByIdDesc("stop", stop.getId().toString(), "delivery_man", man.getFullName())
        .map(ChangeLogEntry::getChangedAt);
  }

  /**
   * He was already busy with this visit when it was given to somebody else, only nobody could know it. So it is his again,
   * if the other one has not done anything yet.
   */
  @Transactional
  public void takeBack(UUID id, User man, Instant when) {
    stopRepository.findOrdersOf(List.of(id)).forEach(orderRepository::findForUpdate);
    Stop stop = stopRepository.findById(id).orElse(null);
    if (stop == null || isSame(stop.getDeliveryMan(), man) || stop.getState() != StopState.open && stop.getState() != StopState.planned
        || stop.getOrder().hasLeftWith(stop) || lostAt(stop, man).filter(lost -> lost.isAfter(when)).isEmpty()) {
      return;
    }
    User other = stop.getDeliveryMan();
    stop.setDeliveryMan(man);
    stop.setState(StopState.planned);
    showInOrder(stop, man);
    historyService.orderChanged(stop.getOrder().getId(), "stop", id, "delivery_man", other == null ? null : other.getFullName(), man.getFullName(),
        "He was already there, but his phone had no internet");
    if (other != null) {
      tell(other, News.NOT_YOURS, List.of(stop), null);
    }
    notificationService.notifyAdmins(MessageKind.visits, stop.getOrder(), null, "The visit is with " + man.getFullName() + " again: " + stop.getOrder().getOrderNumber(),
        "He was already busy with it when it was moved, but his phone had no internet.");
  }

  // ── Used by the booking ──────────────────────────────────────────────────────

  /** A visit is offered first to the delivery man who always comes to this area. */
  void offerToUsualMan(Stop visit) {
    User usual = visit.getArea().getUsualDeliveryMan();
    boolean comes = usual != null && rightsService.does(usual, Right.DELIVER);
    visit.setDeliveryMan(comes ? usual : null);
    visit.setState(comes ? StopState.planned : StopState.open);
  }

  /** The order says "planned" while somebody has the visit. For the way back only when the clothes are ready. */
  void showInOrder(Stop visit, User who) {
    LaundryOrder order = visit.getOrder();
    boolean planned = visit.getState() == StopState.planned;
    if (visit.getKind() == StopKind.pickup) {
      orderSteps.to(order, planned ? OrderStatus.pickup_planned : OrderStatus.booked, who, Instant.now(), null);
    } else if (order.getStatus() == OrderStatus.ready || order.getStatus() == OrderStatus.delivery_planned) {
      orderSteps.to(order, planned ? OrderStatus.delivery_planned : OrderStatus.ready, who, Instant.now(), null);
    }
  }

  void tellAboutNewVisits(LaundryOrder order) {
    order.getStops().stream().filter(stop -> stop.getDeliveryMan() != null)
        .forEach(stop -> tell(stop.getDeliveryMan(), News.YOURS, List.of(stop), null));
  }

  /** @param before who had it, or nobody */
  void tellAboutMovedVisit(Stop visit, User before, String timeBefore) {
    User now = visit.getDeliveryMan();
    if (before != null && !isSame(before, now)) {
      tell(before, News.NOT_YOURS, List.of(visit), timeBefore);
      before = null;
    }
    if (now != null) {
      tell(now, before == null ? News.YOURS : News.CHANGED, List.of(visit), null);
    }
  }

  void tellAboutCancelledVisit(Stop visit) {
    if (visit.getDeliveryMan() != null) {
      tell(visit.getDeliveryMan(), News.CANCELLED, List.of(visit), null);
    }
  }

  /** "Sat 26 Dec, 10 am – 12 pm" */
  static String timeOf(Stop visit) {
    return visit.getDay().format(DAY) + ", " + ShopTime.hours(visit.getWindow().getStartsAt(), visit.getWindow().getEndsAt());
  }

  /** The same with the name of the delivery man, if somebody has the visit. */
  static String visitText(Stop visit) {
    return timeOf(visit) + (visit.getDeliveryMan() == null ? "" : ", " + visit.getDeliveryMan().getFullName());
  }

  @RequiredArgsConstructor
  private enum News {
    YOURS("New visit for you", " new visits for you"),
    NOT_YOURS("A visit is not yours any more", " visits are not yours any more"),
    CHANGED("A visit has changed", " visits have changed"),
    CANCELLED("Cancelled: do not go there", " visits are cancelled: do not go there");

    private final String one;
    private final String many;
  }

  /** Only about lists that he has already seen: today's, and from the evening on tomorrow's. */
  private void tell(User man, News news, List<Stop> visits, String oldTime) {
    List<Stop> seen = visits.stream().filter(visit -> isListOut(visit.getDay())).toList();
    if (seen.isEmpty()) {
      return;
    }
    String body = seen.stream()
        .map(visit -> (visit.getKind() == StopKind.pickup ? "Pickup " : "Delivery ") + visit.getOrder().getOrderNumber()
            + ", " + (oldTime == null ? timeOf(visit) : oldTime) + ", " + visit.getArea().getName())
        .collect(Collectors.joining("\n"));
    notificationService.notifyUser(man, MessageKind.visits, seen.get(0).getOrder(), null, seen.size() == 1 ? news.one : seen.size() + news.many, body);
  }

  private static boolean isSame(User one, User other) {
    return one != null && other != null && one.getId().equals(other.getId());
  }

  static boolean isListOut(LocalDate day) {
    return !Instant.now().isBefore(listIsOutAt(day));
  }

  static Instant listIsOutAt(LocalDate day) {
    return ShopTime.at(day.minusDays(1), LIST_IS_OUT);
  }
}
