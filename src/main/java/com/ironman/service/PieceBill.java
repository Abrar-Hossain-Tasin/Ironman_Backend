package com.ironman.service;

import com.ironman.model.LaundryOrder;
import com.ironman.model.MessageKind;
import com.ironman.model.Piece;
import com.ironman.model.PieceMark;
import java.math.BigDecimal;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** A piece costs nothing any more, because of the shop. The order gets cheaper by its price, and never dearer. */
@Component
@RequiredArgsConstructor
public class PieceBill {
  private final CouponService couponService;
  private final MoneyService moneyService;
  private final NotificationService notificationService;

  /** @return what was paid too much now, or 0 */
  @Transactional(propagation = Propagation.MANDATORY)
  public BigDecimal free(Piece piece, PieceMark mark, String reason) {
    LaundryOrder order = piece.getOrder();
    PriceRule.Bill bill = PriceRule.less(order, order.getServicesTotal().subtract(piece.getPrice()));
    piece.setMark(mark);
    piece.setPrice(BigDecimal.ZERO);
    piece.setPriceReason(reason);
    return write(order, bill, reason);
  }

  /** The new total. If more was paid, the accounts admin has to give it back. */
  @Transactional(propagation = Propagation.MANDATORY)
  public BigDecimal write(LaundryOrder order, PriceRule.Bill bill, String reason) {
    bill.writeInto(order);
    couponService.set(order, bill.discount());
    BigDecimal tooMuch = moneyService.of(order).due().negate();
    if (tooMuch.signum() > 0) {
      notificationService.notifyAccounts(MessageKind.give_back, order, null, "Money to give back: " + order.getOrderNumber(),
          MoneyService.text(tooMuch) + " too much was paid. " + reason + ".");
    }
    return tooMuch.max(BigDecimal.ZERO);
  }
}
