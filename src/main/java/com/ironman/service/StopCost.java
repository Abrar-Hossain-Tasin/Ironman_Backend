package com.ironman.service;

import com.ironman.model.DoneWhenStopped;
import com.ironman.model.LaundryOrder;
import com.ironman.model.OrderItem;
import com.ironman.model.Piece;
import com.ironman.model.PieceMark;
import com.ironman.model.ServiceCategory;
import com.ironman.repository.ServicePricingRepository;
import java.math.BigDecimal;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** What an order costs that the customer cancels after the pickup: what is finished, and the two trips. */
@Component
@RequiredArgsConstructor
public class StopCost {
  private final ServicePricingRepository pricingRepository;
  private final CouponService couponService;

  /** The customer cancels, so the delivery charge follows the normal rule: 40 taka also when nothing is finished. */
  public PriceRule.Bill of(LaundryOrder order) {
    BigDecimal services = order.getPieces().stream().map(this::costOf).reduce(BigDecimal.ZERO, BigDecimal::add);
    return PriceRule.bill(services, order.getSettings(), order.getExtraTripCharge(), couponService.discountFor(order, services), order.creditsTogether());
  }

  private BigDecimal costOf(Piece piece) {
    if (piece.getMark() == PieceMark.refused || !piece.isHere() || piece.getDoneWhenStopped() == null) {
      return BigDecimal.ZERO;
    }
    return piece.getDoneWhenStopped() == DoneWhenStopped.finished ? piece.getPrice()
        : piece.getDoneWhenStopped() == DoneWhenStopped.washed ? priceOfWashing(piece.getItem()).orElse(BigDecimal.ZERO) : BigDecimal.ZERO;
  }

  /** The price of "Wash" on the day of the booking, for something that is washed and ironed. Never more than the whole work. */
  public Optional<BigDecimal> priceOfWashing(OrderItem item) {
    ServiceCategory service = item.getServiceCategory();
    return !service.isNeedsCleaning() || !service.isNeedsIroning() ? Optional.empty()
        : pricingRepository.findForCleaningOnly(item.getClothingType().getId(), service.getPart(), item.getOrder().getCreatedAt()).map(item.getUnitPrice()::min);
  }
}
