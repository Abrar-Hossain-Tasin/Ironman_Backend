package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.config.ShopTime;
import com.ironman.dto.money.BackResponse;
import com.ironman.dto.money.RefundRequest;
import com.ironman.dto.money.RefundResponse;
import com.ironman.dto.money.RefundsResponse;
import com.ironman.dto.order.OrderResponse;
import com.ironman.model.LaundryOrder;
import com.ironman.model.MessageKind;
import com.ironman.model.MoneyPlace;
import com.ironman.model.OrderStatus;
import com.ironman.model.PaidWith;
import com.ironman.model.Payment;
import com.ironman.model.Refund;
import com.ironman.model.RefundStatus;
import com.ironman.model.UserRole;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.MoneyPlaceRepository;
import com.ironman.repository.PaymentRepository;
import com.ironman.repository.RefundRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Money back to customers. Never more than was paid too much, so nothing goes back twice. */
@Service
@RequiredArgsConstructor
public class RefundService {
  private static final int DAYS_SHOWN = 60;

  private final PrincipalService principalService;
  private final OrderAccess orderAccess;
  private final LaundryOrderRepository orderRepository;
  private final PaymentRepository paymentRepository;
  private final RefundRepository refundRepository;
  private final MoneyPlaceRepository placeRepository;
  private final MoneyService moneyService;
  private final CashService cashService;
  private final CreditService creditService;
  private final NotificationService notificationService;

  /** The list of the accounts admin: what has to go back, and what went back. */
  @Transactional(readOnly = true)
  public RefundsResponse all() {
    List<LaundryOrder> orders = orderRepository.findAllById(placeRepository.overpaid());
    var money = moneyService.of(orders);
    var toGiveBack = orders.stream().map(order -> new RefundsResponse.ToGiveBack(order.getId(), order.getOrderNumber(), order.getCustomer().getFullName(), order.getCustomer().getPhone(),
        money.get(order.getId()).due().negate(), order.getStatus() == OrderStatus.cancelled, bkashPhoneOf(order))).toList();
    return new RefundsResponse(toGiveBack, refundRepository.findByRequestedAtGreaterThanEqualOrderByRequestedAtDesc(ShopTime.startOf(ShopTime.today().minusDays(DAYS_SHOWN))).stream()
        .map(RefundResponse::from).toList(), creditService.given());
  }

  /** What the customer sees on the page of the order, too. */
  @Transactional(readOnly = true)
  public BackResponse ofOrder(UUID orderId) {
    LaundryOrder order = orderAccess.load(orderId);
    boolean forOffice = principalService.currentUser().getRole() != UserRole.customer;
    return new BackResponse(refundRepository.findByOrderIdOrderByRequestedAtDesc(order.getId()).stream()
        .filter(refund -> forOffice || refund.getStatus() == RefundStatus.processed).map(RefundResponse::from).toList(), creditService.givenFor(order, forOffice));
  }

  /** Written down after the money was sent or signed for. */
  @Transactional
  public OrderResponse giveBack(UUID orderId, RefundRequest request) {
    LaundryOrder order = orderAccess.loadForUpdate(orderId);
    BigDecimal tooMuch = moneyService.of(order).due().negate();
    if (request.amount().compareTo(tooMuch) > 0) {
      throw new BadRequestException(tooMuch.signum() > 0 ? "Only " + MoneyService.text(tooMuch) + " too much were paid."
          : "Nothing has to go back for this order. A gift for a mistake is a credit.");
    }
    String proof = request.method() == PaidWith.bkash ? request.transactionId() : request.signedBy();
    if (proof == null || proof.isBlank()) {
      throw new BadRequestException(request.method() == PaidWith.bkash ? "Please write down the number of bKash." : "Who signed for the cash? Please write the name.");
    }
    cashService.lock(ShopTime.today());
    cashService.mustBeThere(request.method() == PaidWith.bkash ? MoneyPlace.bkash : MoneyPlace.shop_cash, request.amount());
    var refund = new Refund();
    refund.setOrder(order);
    refund.setAmount(request.amount());
    refund.setReason(request.reason().trim());
    refund.setRequestedBy(principalService.currentUser());
    refund.isPaid(request.method(), request.method() == PaidWith.bkash ? proof.trim().toUpperCase(Locale.ROOT) : proof.trim(), principalService.currentUser());
    refundRepository.saveAndFlush(refund);
    notificationService.notifyUser(order.getCustomer(), MessageKind.refund, order, refund.getId(), "Money back: " + order.getOrderNumber(),
        MoneyService.text(refund.getAmount()) + (request.method() == PaidWith.bkash ? " sent by bKash, number " + refund.getTransactionReference() + "." : " in cash, signed by " + refund.getSignedByName() + "."));
    return moneyService.shown(order);
  }

  /** It was typed wrong. The right one is written down again. */
  @Transactional
  public OrderResponse strikeOut(UUID id, String reason) {
    LaundryOrder order = orderAccess.loadForUpdate(refundRepository.findById(id).orElseThrow(() -> new NotFoundException("Refund not found")).getOrder().getId());
    cashService.lock(ShopTime.today());
    Refund refund = refundRepository.findById(id).orElseThrow();
    if (refund.getStatus() != RefundStatus.processed) {
      throw new BadRequestException("This refund does not count any more already.");
    }
    refund.strikeOut(principalService.currentUser(), reason.trim());
    refundRepository.flush();
    return moneyService.shown(order);
  }

  private String bkashPhoneOf(LaundryOrder order) {
    return paymentRepository.findByOrderIdOrderByCollectedAtDesc(order.getId()).stream().filter(payment -> payment.getMethod() == PaidWith.bkash && payment.getStruckAt() == null)
        .map(Payment::getPayerPhone).filter(Objects::nonNull).findFirst().orElse(null);
  }
}
