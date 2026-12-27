package com.ironman.service;

import com.ironman.config.WholeTaka;
import com.ironman.dto.order.OrderResponse;
import com.ironman.dto.payment.Money;
import com.ironman.model.LaundryOrder;
import com.ironman.repository.OrderMoneyRepository;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** What was paid for an order and what is still due, everywhere the same. */
@Component
@RequiredArgsConstructor
public class MoneyService {
  private final OrderMoneyRepository moneyRepository;
  private final PrincipalService principalService;
  private final StopCost stopCost;

  public Money of(LaundryOrder order) {
    return of(List.of(order)).get(order.getId());
  }

  /** One question for all of them. */
  public Map<UUID, Money> of(Collection<LaundryOrder> orders) {
    if (orders.isEmpty()) {
      return Map.of();
    }
    Map<UUID, LaundryOrder> byId = orders.stream().collect(Collectors.toMap(LaundryOrder::getId, Function.identity(), (one, same) -> one));
    return moneyRepository.find(byId.keySet()).stream().collect(Collectors.toMap(OrderMoneyRepository.OrderMoney::getId,
        sums -> new Money(sums.getPaid(), sums.getUnchecked(), sums.getRefunded(), sums.getDue(),
            sums.getDue().subtract(byId.get(sums.getId()).priceOfWhatIsNotBroughtBack()))));
  }

  /** The order as the person who asks may see it. */
  public OrderResponse shown(LaundryOrder order) {
    return shown(List.of(order)).get(0);
  }

  public List<OrderResponse> shown(List<LaundryOrder> orders) {
    var role = principalService.currentUser().getRole();
    Map<UUID, Money> money = of(orders);
    return orders.stream().map(order -> OrderResponse.from(order, role, money.get(order.getId()), order.getStopCountedAt() == null ? null : stopCost.of(order))).toList();
  }

  /** "BDT 1,350" and "BDT 296.50", as the pages write it. */
  static String text(BigDecimal amount) {
    String form = WholeTaka.Check.isWhole(amount) ? "#,##0" : "#,##0.00";
    return "BDT " + new DecimalFormat(form, DecimalFormatSymbols.getInstance(Locale.ENGLISH)).format(amount);
  }
}
