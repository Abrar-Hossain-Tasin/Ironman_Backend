package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.config.Right;
import com.ironman.config.ShopTime;
import com.ironman.dto.money.CashOfficeResponse;
import com.ironman.dto.money.EnvelopeRequest;
import com.ironman.dto.money.EnvelopeResponse;
import com.ironman.dto.money.MyCashResponse;
import com.ironman.dto.money.PlaceResponse;
import com.ironman.dto.money.TransferRequest;
import com.ironman.dto.money.TransferResponse;
import com.ironman.dto.payment.PaymentResponse;
import com.ironman.model.CashEnvelope;
import com.ironman.model.Expense;
import com.ironman.model.ExpenseKind;
import com.ironman.model.HandedTo;
import com.ironman.model.MessageKind;
import com.ironman.model.MoneyPlace;
import com.ironman.model.MoneyTransfer;
import com.ironman.model.PaidWith;
import com.ironman.model.Payment;
import com.ironman.model.ShopDay;
import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.repository.CashEnvelopeRepository;
import com.ironman.repository.ExpenseRepository;
import com.ironman.repository.MoneyPlaceRepository;
import com.ironman.repository.MoneyTransferRepository;
import com.ironman.repository.PaymentRepository;
import com.ironman.repository.ShopDayRepository;
import com.ironman.repository.UserRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cash from the door to the closed day: change, envelopes, the count, differences, and money that moves inside the shop.
 * What stands on a name is never typed. The database reads it from the payments, envelopes and transfers (view money_places).
 */
@Service
@RequiredArgsConstructor
public class CashService {
  private static final Map<MoneyPlace, Set<MoneyPlace>> WAYS = new EnumMap<>(Map.of(
      MoneyPlace.owner, EnumSet.of(MoneyPlace.shop_cash, MoneyPlace.bkash),
      MoneyPlace.shop_cash, EnumSet.of(MoneyPlace.owner, MoneyPlace.bkash),
      MoneyPlace.bkash, EnumSet.of(MoneyPlace.owner, MoneyPlace.shop_cash)));

  private final PrincipalService principalService;
  private final RightsService rightsService;
  private final UserRepository userRepository;
  private final PaymentRepository paymentRepository;
  private final CashEnvelopeRepository envelopeRepository;
  private final MoneyTransferRepository transferRepository;
  private final ExpenseRepository expenseRepository;
  private final MoneyPlaceRepository placeRepository;
  private final ShopDayRepository dayRepository;
  private final SettingsService settingsService;
  private final NotificationService notificationService;
  private final HistoryService historyService;

  // ── The delivery man ─────────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public MyCashResponse mine() {
    User me = principalService.currentUser();
    var lines = paymentRepository.findWithoutEnvelope(me.getId()).stream()
        .map(payment -> new MyCashResponse.Line(payment.getOrder().getId(), payment.getOrder().getOrderNumber(), payment.getPaidByName(), payment.getAmount(),
            payment.getCollectedAt(), payment.getToCheck() != null && payment.getVerifiedAt() == null)).toList();
    var pocket = pocketOf(me.getId());
    var given = transferRepository.findByPersonIdAndMadeAtAfterOrderByMadeAtDesc(me.getId(), pocket.last()).stream()
        .filter(one -> one.getFromPlace() == MoneyPlace.shop_cash).map(TransferResponse::from).toList();
    var removed = paymentRepository.findByCashHolderIdAndEnvelopeIsNullAndStruckAtAfterOrderByStruckAtDesc(me.getId(), pocket.last()).stream()
        .map(payment -> new MyCashResponse.Removed(payment.getOrder().getId(), payment.getOrder().getOrderNumber(), payment.getAmount(), payment.getStruckAt(), payment.getStruckReason())).toList();
    return new MyCashResponse(pocket.onName(), pocket.change(), pocket.before(), given, lines, removed, shown(envelopeRepository.findTop14ByDeliveryManIdOrderByClosedAtDesc(me.getId())));
  }

  /** Everything that is on the name goes into it, also the change. What is missing stays on the name until it is counted and explained. */
  @Transactional
  public MyCashResponse close(EnvelopeRequest request) {
    User me = principalService.currentUser();
    lock(ShopTime.today());
    var pocket = pocketOf(me.getId());
    if (pocket.onName().signum() == 0) {
      throw new BadRequestException("There is no cash on your name.");
    }
    if (pocket.onName().compareTo(request.expected()) != 0) {
      throw new BadRequestException("The list has changed: " + MoneyService.text(pocket.onName()) + " stand on your name now. Please look again.");
    }
    var envelope = new CashEnvelope();
    envelope.setDeliveryMan(me);
    envelope.setExpectedAmount(pocket.onName());
    envelope.setCarriedAmount(pocket.before());
    envelope.setAmount(request.amount());
    envelope.setHandedTo(request.handedTo());
    String waits = request.waiting() == 0 ? "" : request.waiting() + (request.waiting() == 1 ? " step still waits" : " steps still wait") + " on the phone, so more cash can follow.";
    String note = ((request.note() == null ? "" : request.note().trim()) + " " + waits).trim();
    envelope.setNote(note.isEmpty() ? null : note);
    envelopeRepository.saveAndFlush(envelope);
    paymentRepository.findWithoutEnvelope(me.getId()).forEach(payment -> payment.setEnvelope(envelope));
    notificationService.notifyAccounts(MessageKind.cash, null, envelope.getId(), "Envelope of " + me.getFullName(),
        MoneyService.text(request.amount()) + (request.handedTo() == HandedTo.box ? " in the box." : " for you.")
            + (request.amount().compareTo(pocket.onName()) == 0 ? "" : " On the name were " + MoneyService.text(pocket.onName()) + ".") + (waits.isEmpty() ? "" : " " + waits));
    paymentRepository.flush();
    return mine();
  }

  /** The own words about a difference. They stand beside the count, and the owner reads them before deciding. */
  @Transactional
  public MyCashResponse answer(UUID id, String words) {
    User me = principalService.currentUser();
    CashEnvelope envelope = envelopeRepository.findForUpdate(id).filter(one -> one.getDeliveryMan().getId().equals(me.getId()))
        .orElseThrow(() -> new NotFoundException("Envelope not found"));
    EnvelopeResponse result = shown(List.of(envelope)).get(0);
    if (result.difference() == null || result.difference().signum() == 0) {
      throw new BadRequestException("There is no difference to say something about.");
    }
    if (envelope.getAnswer() != null) {
      throw new BadRequestException("You have said this already: " + envelope.getAnswer());
    }
    envelope.answer(words.trim());
    envelopeRepository.flush();
    notificationService.notifyAccounts(MessageKind.cash, null, null, me.getFullName() + " about the envelope of " + ShopTime.text(envelope.getBusinessDay()), Bangla.typed(words));
    return mine();
  }

  // ── The accounts admin ───────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public CashOfficeResponse office() {
    LocalDate today = ShopTime.today();
    List<LocalDate> days = placeRepository.openDays(today);
    var envelopes = shown(envelopeRepository.findByBusinessDayInOrderByClosedAt(days)).stream().collect(Collectors.groupingBy(EnvelopeResponse::day));
    var without = placeRepository.withoutEnvelope(today).stream().collect(Collectors.groupingBy(MoneyPlaceRepository.WithoutEnvelope::getDay));
    var numbers = paymentRepository.findToCheck().stream().filter(payment -> payment.getMethod() == PaidWith.bkash)
        .collect(Collectors.groupingBy(Payment::getBusinessDay, Collectors.counting()));
    var toClose = days.stream().map(day -> dayToClose(day, today, envelopes.getOrDefault(day, List.of()), without.getOrDefault(day, List.of()), numbers.getOrDefault(day, 0L))).toList();
    return new CashOfficeResponse(toClose, places(), men(), settingsService.numbers().getChangeAmount(),
        transferRepository.findByBusinessDayBetweenOrderByMadeAtDesc(today.minusDays(6), today).stream().map(TransferResponse::from).toList());
  }

  private static CashOfficeResponse.DayToClose dayToClose(LocalDate day, LocalDate today, List<EnvelopeResponse> envelopes, List<MoneyPlaceRepository.WithoutEnvelope> without, long numbers) {
    var open = new ArrayList<String>();
    without.forEach(one -> open.add(one.getName() + " has " + MoneyService.text(one.getAmount()) + " without an envelope."));
    envelopes.stream().filter(one -> one.countedAt() == null).collect(Collectors.groupingBy(EnvelopeResponse::man, LinkedHashMap::new, Collectors.counting()))
        .forEach((man, number) -> open.add(number == 1 ? "The envelope of " + man + " is not counted." : number + " envelopes of " + man + " are not counted."));
    envelopes.stream().filter(EnvelopeResponse::red).forEach(one -> open.add("The difference of " + one.man() + " has no explanation."));
    if (numbers > 0) {
      open.add(numbers + (numbers == 1 ? " bKash number is" : " bKash numbers are") + " not checked.");
    }
    if (day.equals(today)) {
      open.add("Today can be closed from tomorrow on.");
    }
    return new CashOfficeResponse.DayToClose(day, envelopes, without.stream().map(one -> new CashOfficeResponse.Without(one.getId(), one.getName(), one.getAmount())).toList(),
        numbers, open, open.isEmpty());
  }

  /** The orders behind an envelope, for counting it together. */
  @Transactional(readOnly = true)
  public List<PaymentResponse> paymentsOf(UUID envelope) {
    return paymentRepository.findByEnvelopeIdOrderByCollectedAt(envelope).stream().map(PaymentResponse::from).toList();
  }

  /** What is really in the envelope. The delivery man gets it as a receipt. */
  @Transactional
  public CashOfficeResponse count(UUID id, BigDecimal found) {
    CashEnvelope envelope = envelopeRepository.findForUpdate(id).orElseThrow(() -> new NotFoundException("Envelope not found"));
    User me = principalService.currentUser();
    if (envelope.getCountedAt() != null) {
      if (envelope.getCountedAmount().compareTo(found) == 0) {
        return office(); // a second tap
      }
      throw new BadRequestException(envelope.getCountedBy().getFullName() + " has counted this envelope already.");
    }
    envelope.count(found, me);
    envelopeRepository.flush();
    EnvelopeResponse result = shown(List.of(envelope)).get(0);
    String difference = result.difference().signum() == 0 ? "That is right." : MoneyService.text(result.difference().abs())
        + (result.difference().signum() < 0 ? " less" : " more") + " than on your name (" + MoneyService.text(result.expected()) + ")."
        + (result.red() ? " Please count it together at the start of your next shift. Nobody takes it from your pay." : "");
    notificationService.notifyUser(envelope.getDeliveryMan(), MessageKind.cash, null, id, "Your envelope: " + MoneyService.text(found) + " counted",
        "Counted by " + me.getFullName() + ". " + difference);
    if (envelope.getDeliveryMan().getId().equals(me.getId()) && me.getRole() != UserRole.owner) {
      // Allowed since the owner can give one person both kinds of work, but never in silence
      notificationService.notifyOwner(MessageKind.cash, null, null, "Own envelope counted: " + me.getFullName(),
          me.getFullName() + " has brought this cash and has counted it too: " + MoneyService.text(found) + ".");
    }
    if (result.red()) {
      // The first message about this envelope has its id already. An envelope is counted only once
      notificationService.notifyAccounts(MessageKind.cash, null, null, "Another amount: envelope of " + result.man(),
          MoneyService.text(found) + " instead of " + MoneyService.text(result.expected()) + ". It needs an explanation.");
    }
    return office();
  }

  /** One digit too many, for example. Only as long as nothing was built on the wrong number. The delivery man and the owner are told. */
  @Transactional
  public CashOfficeResponse recount(UUID id, BigDecimal found, String reason) {
    CashEnvelope envelope = envelopeRepository.findForUpdate(id).orElseThrow(() -> new NotFoundException("Envelope not found"));
    User man = envelope.getDeliveryMan();
    if (envelope.getCountedAt() == null) {
      throw new BadRequestException("This envelope is not counted yet.");
    }
    BigDecimal before = envelope.getCountedAmount();
    if (before.compareTo(found) == 0) {
      throw new BadRequestException("This is the same amount as before.");
    }
    if (envelope.getRecountedAt() != null) {
      throw new BadRequestException("This count was corrected already. Please add an explanation instead.");
    }
    if (lock(envelope.getBusinessDay()).getBooksClosedAt() != null || envelope.getExplanation() != null
        || !envelopeRepository.findFirstByDeliveryManIdOrderByClosedAtDesc(man.getId()).orElseThrow().getId().equals(id)) {
      throw new BadRequestException("This count cannot be corrected any more: the day is closed, the difference is explained, or " + man.getFullName() + " has handed in another envelope since.");
    }
    if (found.compareTo(before) < 0) {
      mustBeThere(MoneyPlace.shop_cash, before.subtract(found));
    }
    User me = principalService.currentUser();
    envelope.countAgain(found, reason, me);
    envelopeRepository.flush();
    historyService.changed("envelope", id, "counted", before, found, reason);
    String text = MoneyService.text(found) + " instead of " + MoneyService.text(before) + ", by " + me.getFullName() + ": " + Bangla.typed(reason);
    notificationService.notifyUser(man, MessageKind.cash, null, null, "The count of your envelope was corrected", text);
    if (me.getRole() != UserRole.owner) {
      notificationService.notifyOwner(MessageKind.cash, null, null, "Count corrected: envelope of " + man.getFullName(), text);
    }
    return office();
  }

  /** After both have counted it together. What is missing stays on the name until it comes, or until the owner takes it off. */
  @Transactional
  public CashOfficeResponse explain(UUID id, String explanation) {
    CashEnvelope envelope = envelopeRepository.findForUpdate(id).orElseThrow(() -> new NotFoundException("Envelope not found"));
    if (envelope.getExplanation() != null) {
      throw new BadRequestException("This has an explanation already: " + envelope.getExplanation());
    }
    EnvelopeResponse result = shown(List.of(envelope)).get(0);
    if (result.difference() == null || result.difference().signum() == 0) {
      throw new BadRequestException("There is no difference to explain.");
    }
    envelope.explain(explanation.trim(), principalService.currentUser());
    envelopeRepository.flush();
    notificationService.notifyUser(envelope.getDeliveryMan(), MessageKind.cash, null, null, "Your envelope: explained", Bangla.typed(explanation));
    return office();
  }

  @Transactional
  public CashOfficeResponse giveChange(UUID personId, BigDecimal amount) {
    User man = userRepository.findById(personId).filter(user -> user.isActive() && rightsService.of(user).contains(Right.DELIVER))
        .orElseThrow(() -> new NotFoundException("Delivery man not found"));
    lock(ShopTime.today());
    transfer(MoneyPlace.shop_cash, MoneyPlace.delivery_man, man, amount, "Change for the day");
    notificationService.notifyUser(man, MessageKind.cash, null, null, MoneyService.text(amount) + " change for you", "It stands on your name and goes back with your envelope.");
    return office();
  }

  @Transactional
  public CashOfficeResponse move(TransferRequest request) {
    if (!WAYS.getOrDefault(request.from(), Set.of()).contains(request.to())) {
      throw new BadRequestException("Money cannot go this way.");
    }
    lock(ShopTime.today());
    transfer(request.from(), request.to(), null, request.amount(), request.reason().trim());
    return office();
  }

  /** After it, nothing of this day changes any more. A correction is a new entry of today. */
  @Transactional
  public CashOfficeResponse closeDay(LocalDate day, String note) {
    ShopDay shopDay = lock(day);
    if (shopDay.getBooksClosedAt() == null) {
      shopDay.closeBooks(principalService.currentUser(), note == null || note.isBlank() ? null : note.trim());
      dayRepository.flush(); // the database refuses if something is still open: check_day_closing
    }
    return office();
  }

  // ── The owner ────────────────────────────────────────────────────────────────

  /** Nobody finds the money, and nobody pays it out of the own pocket. Only the owner takes it off the name. */
  @Transactional
  public CashOfficeResponse takeOffTheName(UUID personId, String reason) {
    User man = userRepository.findById(personId).orElseThrow(() -> new NotFoundException("Person not found"));
    lock(ShopTime.today());
    if (envelopeRepository.existsByDeliveryManIdAndCountedAtIsNull(personId)) {
      throw new BadRequestException("An envelope of " + man.getFullName() + " is not counted yet.");
    }
    BigDecimal before = pocketOf(personId).before();
    if (before.signum() == 0) {
      throw new BadRequestException("Nothing is open on the name of " + man.getFullName() + ".");
    }
    User me = principalService.currentUser();
    if (before.signum() > 0) {
      var shortage = new Expense();
      shortage.setKind(ExpenseKind.SHORTAGE);
      shortage.setDescription(reason.trim());
      shortage.setAmount(before);
      shortage.setPaidFrom(MoneyPlace.delivery_man);
      shortage.setCashHolder(man);
      shortage.setTakenByName("Nobody knows");
      shortage.setPaidBy(me);
      expenseRepository.saveAndFlush(shortage);
    } else {
      transfer(MoneyPlace.surplus, MoneyPlace.delivery_man, man, before.negate(), reason.trim());
    }
    notificationService.notifyUser(man, MessageKind.cash, null, null, "Taken off your name: " + MoneyService.text(before.abs()), Bangla.typed(reason) + ". Nothing is cut from your pay.");
    return office();
  }

  // ── Used by the other money services ─────────────────────────────────────────

  List<PlaceResponse> places() {
    return placeRepository.places().stream().map(PlaceResponse::from).toList();
  }

  List<EnvelopeResponse> envelopesOf(LocalDate day) {
    return shown(envelopeRepository.findByBusinessDayInOrderByClosedAt(List.of(day)));
  }

  /** Active delivery men, and everybody else who still has money on the name. */
  List<CashOfficeResponse.Man> men() {
    Map<UUID, BigDecimal> onName = placeRepository.places().stream().filter(place -> place.getPlace().equals(MoneyPlace.delivery_man.name()))
        .collect(Collectors.toMap(MoneyPlaceRepository.Place::getPersonId, MoneyPlaceRepository.Place::getAmount));
    return rightsService.staff().stream()
        .filter(worker -> onName.containsKey(worker.user().getId()) || worker.user().isActive() && worker.does(Right.DELIVER))
        .map(worker -> {
          User user = worker.user();
          var pocket = pocketOf(user.getId());
          return new CashOfficeResponse.Man(user.getId(), user.getFullName(), pocket.onName(), pocket.change(), pocket.before());
        }).toList();
  }

  /** The books are the only ones who know how much is there. Without this, money could be spent that never came in. */
  void mustBeThere(MoneyPlace place, BigDecimal amount) {
    if (place != MoneyPlace.shop_cash && place != MoneyPlace.bkash) {
      return;
    }
    BigDecimal there = placeRepository.at(place.name(), null);
    if (there.compareTo(amount) < 0) {
      throw new BadRequestException("Only " + MoneyService.text(there) + (place == MoneyPlace.bkash ? " are in bKash" : " are in the shop's cash")
          + " as far as the app knows. If more is there, write down first where it came from, for example from the owner.");
    }
  }

  /** Everything that changes money waits here for each other, and a closed day stays closed. */
  ShopDay lock(LocalDate day) {
    dayRepository.open(day);
    return dayRepository.findForUpdate(day).orElseThrow(() -> new NotFoundException("Day not found"));
  }

  // ── Small steps ──────────────────────────────────────────────────────────────

  /**
   * @param onName everything
   * @param change got after the last envelope
   * @param before what earlier envelopes left on the name
   * @param last   the moment of the last envelope
   */
  private record Pocket(BigDecimal onName, BigDecimal change, BigDecimal before, Instant last) {}

  private Pocket pocketOf(UUID man) {
    Instant last = envelopeRepository.findFirstByDeliveryManIdOrderByClosedAtDesc(man).map(CashEnvelope::getClosedAt).orElse(Instant.EPOCH);
    BigDecimal onName = placeRepository.at(MoneyPlace.delivery_man.name(), man);
    BigDecimal change = transferRepository.sumOfChange(man, last);
    return new Pocket(onName, change, onName.subtract(change).subtract(paymentRepository.sumWithoutEnvelope(man)), last);
  }

  private List<EnvelopeResponse> shown(Collection<CashEnvelope> envelopes) {
    if (envelopes.isEmpty()) {
      return List.of();
    }
    var results = envelopeRepository.results(envelopes.stream().map(CashEnvelope::getId).toList()).stream()
        .collect(Collectors.toMap(CashEnvelopeRepository.Result::getId, Function.identity()));
    return envelopes.stream().map(one -> EnvelopeResponse.from(one, results.get(one.getId()))).toList();
  }

  private void transfer(MoneyPlace from, MoneyPlace to, User person, BigDecimal amount, String reason) {
    mustBeThere(from, amount);
    var transfer = new MoneyTransfer();
    transfer.setFromPlace(from);
    transfer.setToPlace(to);
    transfer.setPerson(person);
    transfer.setAmount(amount);
    transfer.setReason(reason);
    transfer.setMadeBy(principalService.currentUser());
    transferRepository.saveAndFlush(transfer);
  }
}
