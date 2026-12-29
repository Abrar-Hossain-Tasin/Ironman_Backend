package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.config.Right;
import com.ironman.config.ShopTime;
import com.ironman.dto.money.BackResponse;
import com.ironman.dto.money.CreditRequest;
import com.ironman.dto.money.BackResponse;
import com.ironman.dto.money.CreditResponse;
import com.ironman.model.Credit;
import com.ironman.model.LaundryOrder;
import com.ironman.model.MessageKind;
import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.repository.CreditRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Credits for the next order. They are used at the booking by themselves, unless the customer keeps them. */
@Service
@RequiredArgsConstructor
public class CreditService {
  private static final int DAYS_SHOWN = 60;

  private final PrincipalService principalService;
  private final RightsService rightsService;
  private final OrderAccess orderAccess;
  private final CreditRepository creditRepository;
  private final SettingsService settingsService;
  private final NotificationService notificationService;

  /** What the customer who asks can use today. */
  @Transactional(readOnly = true)
  public List<CreditResponse> mine() {
    return usable(principalService.currentUser()).stream().map(credit -> CreditResponse.from(credit, false)).toList();
  }

  List<CreditResponse> given() {
    return creditRepository.findByGivenAtGreaterThanEqualOrderByGivenAtDesc(ShopTime.startOf(ShopTime.today().minusDays(DAYS_SHOWN))).stream()
        .map(credit -> CreditResponse.from(credit, true)).toList();
  }

  List<CreditResponse> givenFor(LaundryOrder order, boolean forOffice) {
    return creditRepository.findByFromOrderIdOrderByGivenAtDesc(order.getId()).stream().filter(credit -> forOffice || credit.getStruckAt() == null)
        .map(credit -> CreditResponse.from(credit, forOffice)).toList();
  }

  /** For something that went wrong with this order. Whoever has a limit has it for each order, also in several steps. */
  @Transactional
  public CreditResponse give(UUID orderId, CreditRequest request) {
    LaundryOrder order = orderAccess.loadForUpdate(orderId);
    User me = principalService.currentUser();
    var numbers = settingsService.numbers();
    if (!principalService.may(Right.ALL_CREDITS)) {
      BigDecimal before = givenWithALimit(orderId);
      if (before.add(request.amount()).compareTo(numbers.getCreditLimit()) > 0) {
        throw new BadRequestException("You can give up to " + MoneyService.text(numbers.getCreditLimit()) + " for an order."
            + (before.signum() > 0 ? " " + MoneyService.text(before) + " of it are given already." : "") + " For more, please ask the accounts admin.");
      }
    }
    return CreditResponse.from(write(order, request.amount(), request.reason().trim(), me), true);
  }

  BackResponse.CreditLimit limitFor(LaundryOrder order) {
    if (principalService.may(Right.ALL_CREDITS) || !principalService.may(Right.CREDITS)) {
      return null;
    }
    BigDecimal most = settingsService.numbers().getCreditLimit();
    return new BackResponse.CreditLimit(most, most.subtract(givenWithALimit(order.getId())).max(BigDecimal.ZERO));
  }

  /** Several small ones for the same order count together, or the limit would mean nothing. */
  private BigDecimal givenWithALimit(UUID order) {
    return sum(creditRepository.findByFromOrderIdOrderByGivenAtDesc(order).stream()
        .filter(credit -> credit.getStruckAt() == null && !rightsService.of(credit.getGivenBy()).contains(Right.ALL_CREDITS)).toList());
  }

  /** The owner has decided it with the answer to a report. */
  @Transactional(propagation = Propagation.MANDATORY)
  void giveForMistake(LaundryOrder order, BigDecimal amount, String reason) {
    write(order, amount, reason, principalService.currentUser());
  }

  private Credit write(LaundryOrder order, BigDecimal amount, String reason, User me) {
    var credit = new Credit();
    credit.setCustomer(order.getCustomer());
    credit.setFromOrder(order);
    credit.setAmount(amount);
    credit.setReason(reason);
    credit.setGivenBy(me);
    credit.setExpiresOn(ShopTime.today().plusDays(settingsService.numbers().getCreditDays()));
    creditRepository.saveAndFlush(credit);
    notificationService.notifyUser(order.getCustomer(), MessageKind.credit, order, credit.getId(), "A credit for you: " + MoneyService.text(credit.getAmount()),
        Bangla.typed(credit.getReason()) + ". It is taken off your next order, until " + ShopTime.text(credit.getExpiresOn()) + ".");
    if (!principalService.may(Right.ALL_CREDITS)) {
      notificationService.notifyAccounts(MessageKind.credit, order, credit.getId(), "Credit of " + MoneyService.text(credit.getAmount()) + ": " + order.getOrderNumber(),
          "Given by " + me.getFullName() + ": " + Bangla.typed(credit.getReason()));
    }
    return credit;
  }

  /** Only before it is used. Whoever has a limit takes back only the own ones. */
  @Transactional
  public CreditResponse strikeOut(UUID id, String reason) {
    Credit credit = creditRepository.findById(id).orElseThrow(() -> new NotFoundException("Credit not found"));
    User me = principalService.currentUser();
    if (!principalService.may(Right.ALL_CREDITS) && !credit.getGivenBy().getId().equals(me.getId())) {
      throw new BadRequestException("Only the accounts admin or the owner can take back a credit of somebody else.");
    }
    if (credit.getUsedOn() != null || credit.getStruckAt() != null) {
      throw new BadRequestException(credit.getUsedOn() != null ? "This credit is used already." : "This credit is struck out already.");
    }
    credit.strikeOut(me, reason.trim());
    creditRepository.flush();
    notificationService.notifyUser(credit.getCustomer(), MessageKind.credit, credit.getFromOrder(), null, "Credit taken back: " + MoneyService.text(credit.getAmount()),
        "This credit does not count any more. If you have a question, please call us.");
    return CreditResponse.from(credit, true);
  }

  // ── Used by the booking ──────────────────────────────────────────────────────

  List<Credit> usable(User customer) {
    return customer.getRole() == UserRole.customer ? creditRepository.findUsable(customer.getId(), ShopTime.today()) : List.of();
  }

  /** The order was cancelled before the pickup, so the customer can use it again. */
  @Transactional(propagation = Propagation.MANDATORY)
  void giveBack(LaundryOrder order) {
    order.getCredits().forEach(Credit::giveBack);
    order.getCredits().clear();
  }

  static BigDecimal sum(List<Credit> credits) {
    return credits.stream().map(Credit::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
  }
}
