package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.config.ShopTime;
import com.ironman.dto.order.OrderResponse;
import com.ironman.dto.payment.BkashRequest;
import com.ironman.dto.payment.OfficePaymentRequest;
import com.ironman.dto.payment.PayLaterRequest;
import com.ironman.dto.payment.PaymentResponse;
import com.ironman.dto.payment.PaymentState;
import com.ironman.dto.payment.PaymentsResponse;
import com.ironman.config.Right;
import com.ironman.model.LaundryOrder;
import com.ironman.model.MessageKind;
import com.ironman.model.OrderStatus;
import com.ironman.model.PaidWith;
import com.ironman.model.Payment;
import com.ironman.model.Stop;
import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.repository.CashEnvelopeRepository;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.PaymentRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Money from the customers: what came in, how, through whom, and if the office has found it at bKash. */
@Service
@RequiredArgsConstructor
public class PaymentService {
  private final PrincipalService principalService;
  private final OrderAccess orderAccess;
  private final LaundryOrderRepository orderRepository;
  private final PaymentRepository paymentRepository;
  private final CashEnvelopeRepository envelopeRepository;
  private final MoneyService moneyService;
  private final CashService cashService;
  private final HistoryService historyService;
  private final NotificationService notificationService;

  // ── The customer ─────────────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public List<PaymentResponse> ofOrder(UUID orderId) {
    boolean forOffice = principalService.may(Right.SEE_ALL_ORDERS);
    return paymentRepository.findByOrderIdOrderByCollectedAtDesc(orderAccess.load(orderId).getId()).stream()
        .map(payment -> PaymentResponse.from(payment, forOffice)).toList();
  }

  /** The number is typed once. It counts for the amount that is due now, and the office looks it up. */
  @Transactional
  public OrderResponse payWithBkash(UUID orderId, BkashRequest request) {
    LaundryOrder order = orderAccess.loadForUpdate(orderId);
    BigDecimal due = moneyService.of(order).dueNow();
    if (due.signum() <= 0) {
      throw new BadRequestException("Nothing has to be paid for this order now.");
    }
    var payment = payment(order, PaidWith.bkash, due, order.getCustomer().getFullName());
    payment.setPaymentReference(cleaned(request.transactionId()));
    payment.setPayerPhone(request.payerPhone() == null || request.payerPhone().isBlank() ? null : request.payerPhone().trim());
    paymentRepository.save(payment);
    return moneyService.shown(order);
  }

  // ── The accounts admin ───────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public PaymentsResponse between(LocalDate from, LocalDate to) {
    LocalDate last = to == null ? ShopTime.today() : to;
    List<PaymentResponse> payments = paymentRepository.findBetween(from == null ? last : from, last).stream().map(PaymentResponse::from).toList();
    List<PaymentResponse> toCheck = paymentRepository.findToCheck().stream().map(PaymentResponse::from).toList();
    List<String> numbers = toCheck.stream().map(PaymentResponse::transactionId).filter(Objects::nonNull).toList();
    return new PaymentsResponse(toCheck, paymentRepository.findRefused(numbers).stream().map(PaymentsResponse.Refused::from).toList(), payments,
        received(payments, PaidWith.cash), received(payments, PaidWith.bkash));
  }

  /** The number is in the list of bKash. If the amount there is another one, that amount counts. */
  @Transactional
  public PaymentResponse found(UUID id, BigDecimal amount) {
    Payment payment = lock(id);
    if (Boolean.TRUE.equals(payment.getBkashFound())) {
      return PaymentResponse.from(payment); // a second tap
    }
    checkOpen(payment);
    User me = principalService.currentUser();
    if (payment.getMethod() == PaidWith.cash) {
      if (amount != null && amount.compareTo(payment.getAmount()) != 0) {
        throw new BadRequestException("If the amount is wrong, strike it out and write the right one down on the page of the order.");
      }
      payment.confirmCash(me);
      return PaymentResponse.from(payment);
    }
    if (amount != null && amount.compareTo(payment.getAmount()) != 0) {
      payment = replace(payment, amount, "bKash shows " + instead(payment, amount), me);
    }
    payment.lookedUp(true, me);
    LaundryOrder order = payment.getOrder();
    BigDecimal due = moneyService.of(order).dueNow();
    notificationService.notifyUser(order.getCustomer(), MessageKind.payment, order, payment.getId(), "Payment received: " + order.getOrderNumber(),
        MoneyService.text(payment.getAmount()) + " by bKash. Thank you." + (due.signum() > 0 ? " " + MoneyService.text(due) + " are still due." : ""));
    return PaymentResponse.from(payment);
  }

  /** The amount is due again, and the office calls the customer. */
  @Transactional
  public PaymentResponse notFound(UUID id) {
    Payment payment = lock(id);
    if (Boolean.FALSE.equals(payment.getBkashFound())) {
      return PaymentResponse.from(payment);
    }
    checkOpen(payment);
    if (payment.getMethod() == PaidWith.cash) {
      User me = principalService.currentUser();
      payment.strikeOut(me, "This cash was not there: " + payment.getToCheck(), dayToCorrect(payment));
      tellTheOwner(payment, MoneyService.text(payment.getAmount()) + " in cash were not there and do not count.", me, "This cash was not there");
      return PaymentResponse.from(payment);
    }
    payment.lookedUp(false, principalService.currentUser());
    LaundryOrder order = payment.getOrder();
    String amount = MoneyService.text(payment.getAmount());
    notificationService.notifyUser(order.getCustomer(), MessageKind.payment_not_found, order, payment.getId(), "We cannot find your bKash payment",
        "The number " + payment.getPaymentReference() + " for " + order.getOrderNumber() + " is not in our list. Please look at the message of bKash again. "
            + amount + " are due again.");
    notificationService.notifyAdmins(MessageKind.payment_not_found, order, payment.getId(), "bKash not found: " + order.getOrderNumber(), "Please call " + order.getCustomer().getFullName() + ". The number "
        + payment.getPaymentReference() + " is not in the list, and " + amount + " are due again.");
    order.parcelIsWith().ifPresent(man -> notificationService.notifyUser(man, MessageKind.payment_not_found, order, payment.getId(),
        "Please take money: " + order.getOrderNumber(), "The bKash payment was not found. " + amount + " more are due."));
    return PaymentResponse.from(payment);
  }

  /**
   * A payment that was written down wrong. It stays in the list, struck out, and does not count any more.
   *
   * @param amount the right one: it takes the place of the wrong one, with the same person, number and envelope. Null: this payment never came
   */
  @Transactional
  public PaymentResponse strikeOut(UUID id, String reason, BigDecimal amount) {
    Payment wrong = lockAny(id);
    if (wrong.getStruckAt() != null || Boolean.FALSE.equals(wrong.getBkashFound())) {
      throw new BadRequestException("This payment does not count any more already.");
    }
    if (amount != null && amount.compareTo(wrong.getAmount()) == 0) {
      throw new BadRequestException("This is the amount that is written down already.");
    }
    User me = principalService.currentUser();
    Payment result = wrong;
    if (amount == null) {
      wrong.strikeOut(me, reason.trim(), dayToCorrect(wrong));
      paymentRepository.flush();
    } else {
      result = replace(wrong, amount, instead(wrong, amount) + ": " + reason.trim(), me);
      if (wrong.getBkashFound() != null) {
        result.lookedUp(true, me);
      }
    }
    tellAboutTheCorrection(wrong, amount, me, reason.trim());
    return PaymentResponse.from(result);
  }

  /** Everybody who was told the wrong amount, or who carries this cash or the parcel. */
  private void tellAboutTheCorrection(Payment wrong, BigDecimal amount, User me, String reason) {
    LaundryOrder order = wrong.getOrder();
    BigDecimal due = moneyService.of(order).dueNow();
    String how = wrong.getMethod() == PaidWith.cash ? " in cash" : " by bKash";
    String what = amount == null ? "We did not receive " + MoneyService.text(wrong.getAmount()) + how + ", so it does not count."
        : MoneyService.text(amount) + how + ", not " + MoneyService.text(wrong.getAmount()) + ".";
    notificationService.notifyUser(order.getCustomer(), MessageKind.payment, order, null, "Payment corrected: " + order.getOrderNumber(),
        what + (due.signum() > 0 ? " " + MoneyService.text(due) + " are still due." : ""));
    if (amount == null || amount.compareTo(wrong.getAmount()) < 0) {
      tellTheOwner(wrong, what, me, reason);
    }
    if (wrong.getCashHolder() != null) {
      notificationService.notifyUser(wrong.getCashHolder(), MessageKind.cash, order, null, "Cash on your name corrected: " + order.getOrderNumber(),
          what + " Corrected by " + me.getFullName() + ": " + Bangla.typed(reason));
    }
    if (due.signum() > 0) {
      order.parcelIsWith().ifPresent(man -> notificationService.notifyUser(man, MessageKind.payment, order, null, "Please take money: " + order.getOrderNumber(),
          "A payment was corrected. " + MoneyService.text(due) + " are due now."));
    }
  }

  /** Who counts the cash can also make it smaller in the books. So a second person hears it. */
  private void tellTheOwner(Payment wrong, String what, User me, String reason) {
    if (me.getRole() != UserRole.owner) {
      LaundryOrder order = wrong.getOrder();
      notificationService.notifyOwner(MessageKind.payment, order, null, "Payment made smaller: " + order.getOrderNumber(),
          what + " Corrected by " + me.getFullName() + ": " + Bangla.typed(reason));
    }
  }

  /** Paid in the shop, or a number that the customer said in a call. A number is looked up like every other one. */
  @Transactional
  public OrderResponse writeDown(UUID orderId, OfficePaymentRequest request) {
    LaundryOrder order = orderAccess.loadForUpdate(orderId);
    BigDecimal due = moneyService.of(order).due();
    if (request.amount().compareTo(due) > 0) {
      throw new BadRequestException(due.signum() > 0 ? "Only " + MoneyService.text(due) + " are due." : "Nothing has to be paid for this order now.");
    }
    boolean withNumber = request.transactionId() != null && !request.transactionId().isBlank();
    if (withNumber != (request.method() == PaidWith.bkash)) {
      throw new BadRequestException("bKash needs its transaction number, and cash has none.");
    }
    var payment = payment(order, request.method(), request.amount(), request.paidBy().trim());
    payment.setPaymentReference(withNumber ? cleaned(request.transactionId()) : null);
    payment.setNotes(request.note() == null || request.note().isBlank() ? null : request.note().trim());
    paymentRepository.save(payment);
    if (request.method() == PaidWith.cash) {
      notificationService.notifyUser(order.getCustomer(), MessageKind.payment, order, payment.getId(), "Payment received: " + order.getOrderNumber(),
          MoneyService.text(request.amount()) + " in cash, from " + payment.getPaidByName() + ". Thank you.");
    }
    return moneyService.shown(order);
  }

  // ── The owner ────────────────────────────────────────────────────────────────

  /** By the delivery man at the door, or by the office. The owner answers on the phone. */
  @Transactional
  public OrderResponse askPayLater(UUID orderId, String question) {
    LaundryOrder order = orderAccess.loadForUpdate(orderId);
    if (OrderStatus.OVER.contains(order.getStatus()) || order.getPickedUpAt() == null) {
      throw new BadRequestException("This is only possible while the clothes are with us.");
    }
    if (order.isPayLater()) {
      throw new BadRequestException("The owner has said yes already.");
    }
    if (order.getPayLaterAskedAt() != null && order.getPayLaterAllowed() == null) {
      throw new BadRequestException("The owner is asked already. Please wait for the answer.");
    }
    User me = principalService.currentUser();
    order.setPayLaterAskedBy(me);
    order.setPayLaterAskedAt(Instant.now());
    order.setPayLaterQuestion(question.trim());
    order.setPayLaterAllowed(null); // after a no, somebody may ask again
    order.setPayLaterBy(null);
    order.setPayLaterAt(null);
    order.setPayLaterReason(null);
    notificationService.notifyOwner(MessageKind.pay_later, order, null, "May " + order.getCustomer().getFullName() + " pay later? " + order.getOrderNumber(),
        MoneyService.text(moneyService.of(order).due().max(BigDecimal.ZERO)) + " are open. " + me.getFullName() + ": " + Bangla.typed(order.getPayLaterQuestion()));
    return moneyService.shown(order);
  }

  /** With it the parcel is handed over although something is still due. */
  @Transactional
  public OrderResponse allowPayLater(UUID orderId, PayLaterRequest request) {
    LaundryOrder order = orderAccess.loadForUpdate(orderId);
    if (OrderStatus.OVER.contains(order.getStatus())) {
      throw new BadRequestException("The parcel is not with us any more.");
    }
    boolean before = order.isPayLater();
    order.setPayLaterAllowed(request.allowed());
    order.setPayLaterBy(principalService.currentUser());
    order.setPayLaterAt(Instant.now());
    order.setPayLaterReason(request.reason().trim());
    historyService.orderChanged(order.getId(), "order", order.getId(), "pay_later", before, request.allowed(), request.reason().trim());
    var people = new LinkedHashMap<UUID, User>();
    order.parcelIsWith().ifPresent(man -> people.put(man.getId(), man));
    Optional.ofNullable(order.getPayLaterAskedBy()).ifPresent(who -> people.put(who.getId(), who));
    people.values().forEach(man -> notificationService.notifyUser(man, MessageKind.pay_later, order, null, order.getOrderNumber() + (request.allowed() ? ": may pay later" : ": has to pay now"),
        request.allowed() ? "The owner allows it. You can hand over the parcel without the whole amount."
            : "Please hand over the parcel only for the whole amount."));
    return moneyService.shown(order);
  }

  // ── Used at the door ─────────────────────────────────────────────────────────

  BigDecimal cashTakenAt(Stop stop) {
    return paymentRepository.sumCashOf(stop.getId());
  }

  /** Cash stays with the delivery man until the evening. A bKash number is looked up by the office. */
  void takenAtTheDoor(Stop stop, PaidWith method, BigDecimal amount, String transactionId, String paidBy, Instant when) {
    if (amount.signum() == 0) {
      return;
    }
    var payment = payment(stop.getOrder(), method, amount, paidBy);
    payment.setStop(stop);
    payment.setCashHolder(method == PaidWith.cash ? stop.getDeliveryMan() : null);
    payment.setPaymentReference(method == PaidWith.bkash ? cleaned(transactionId) : null);
    payment.setCollectedAt(when);
    putIntoItsEnvelope(payment);
    paymentRepository.save(payment);
  }

  // ── Small steps ──────────────────────────────────────────────────────────────

  /** A phone without internet took it for a step that is not possible any more. The money is there, so it is written down. */
  void cashToCheck(Stop stop, BigDecimal amount, String paidBy, Instant when, String why) {
    var payment = payment(stop.getOrder(), PaidWith.cash, amount, paidBy);
    payment.setStop(stop);
    payment.setCashHolder(principalService.currentUser());
    payment.setCollectedAt(when);
    payment.setToCheck(why);
    putIntoItsEnvelope(payment);
    paymentRepository.save(payment);
  }

  /** A phone without internet reports it later. The envelope of that evening is closed already, and the money was in it. */
  private void putIntoItsEnvelope(Payment payment) {
    if (payment.getCashHolder() != null) {
      envelopeRepository.findFirstByDeliveryManIdAndClosedAtGreaterThanEqualOrderByClosedAt(payment.getCashHolder().getId(), payment.getCollectedAt())
          .ifPresent(payment::setEnvelope);
    }
  }

  /** A number can pay only once. At the door nobody without internet can know that it was used before. */
  boolean isKnown(String transactionId) {
    return paymentRepository.isKnown(cleaned(transactionId));
  }

  private Payment payment(LaundryOrder order, PaidWith method, BigDecimal amount, String paidBy) {
    var payment = new Payment();
    payment.setOrder(order);
    payment.setMethod(method);
    payment.setAmount(amount);
    payment.setPaidByName(paidBy);
    payment.setCollectedBy(principalService.currentUser());
    return payment;
  }

  private static String instead(Payment wrong, BigDecimal amount) {
    return MoneyService.text(amount) + " instead of " + MoneyService.text(wrong.getAmount());
  }

  private Payment replace(Payment wrong, BigDecimal amount, String why, User me) {
    LocalDate day = dayToCorrect(wrong);
    wrong.strikeOut(me, why, day);
    paymentRepository.saveAndFlush(wrong); // first, because the number may be there only once
    var right = payment(wrong.getOrder(), wrong.getMethod(), amount, wrong.getPaidByName());
    right.setStop(wrong.getStop());
    right.setCollectedBy(wrong.getCollectedBy());
    right.setCollectedAt(wrong.getCollectedAt());
    right.setBusinessDay(day);
    right.setCashHolder(wrong.getCashHolder());
    right.setEnvelope(wrong.getEnvelope());
    right.setPaymentReference(wrong.getPaymentReference());
    right.setPayerPhone(wrong.getPayerPhone());
    right.setNotes(wrong.getNotes());
    return paymentRepository.saveAndFlush(right);
  }

  /** While the books of its day are open, that day itself is put right. After that a correction is a new entry of today. */
  private LocalDate dayToCorrect(Payment wrong) {
    LocalDate today = ShopTime.today();
    boolean open = cashService.lock(wrong.getBusinessDay()).getBooksClosedAt() == null;
    if (wrong.getBusinessDay().isBefore(today)) {
      cashService.lock(today);
    }
    return open ? wrong.getBusinessDay() : today;
  }

  /** What the office looks up: a bKash number, or cash that did not fit. */
  private Payment lock(UUID id) {
    Payment payment = lockAny(id);
    if (payment.getMethod() != PaidWith.bkash && payment.getToCheck() == null) {
      throw new NotFoundException("Payment not found");
    }
    return payment;
  }

  /** First the order, so that nobody hands over a parcel while its payment is looked up. */
  private Payment lockAny(UUID id) {
    paymentRepository.findOrderOf(id).ifPresent(orderRepository::findForUpdate);
    return paymentRepository.findById(id).orElseThrow(() -> new NotFoundException("Payment not found"));
  }

  private static void checkOpen(Payment payment) {
    if (payment.getVerifiedAt() != null || payment.getStruckAt() != null) {
      throw new BadRequestException("Somebody was faster. This payment has an answer already.");
    }
  }

  private static BigDecimal received(List<PaymentResponse> payments, PaidWith method) {
    return payments.stream().filter(payment -> payment.method() == method && payment.state() == PaymentState.received)
        .map(PaymentResponse::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  private static String cleaned(String transactionId) {
    return transactionId.trim().toUpperCase(Locale.ROOT);
  }
}
