package com.ironman.service;

import com.ironman.config.ShopTime;
import com.ironman.model.MessageKind;
import com.ironman.model.Stop;
import com.ironman.repository.NotificationRepository;
import com.ironman.repository.StopRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tells customers when their clothes come back, who brings them and what is due. Normally the evening before.
 * What gets ready later is told a few minutes after it is ready.
 */
@Component
@RequiredArgsConstructor
public class DeliveryNews {
  private final StopRepository stopRepository;
  private final NotificationRepository notificationRepository;
  private final NotificationService notificationService;
  private final MoneyService moneyService;

  @Scheduled(cron = "0 */5 * * * *", zone = "${app.timezone}")
  @Transactional
  public void run() {
    LocalDate today = ShopTime.today();
    tellReturnsOf(today);
    if (StopService.isListOut(today.plusDays(1))) {
      tellReturnsOf(today.plusDays(1));
    }
  }

  /** Once for every order. A window that is already over is not news. */
  @Transactional
  public void tellReturnsOf(LocalDate day) {
    Set<UUID> told = notificationRepository.findOrdersTold(MessageKind.return_planned.getBell(), StopService.listIsOutAt(day));
    List<Stop> open = stopRepository.findPlannedReturns(day).stream()
        .filter(visit -> !told.contains(visit.getOrder().getId()) && ShopTime.at(day, visit.getWindow().getEndsAt()).isAfter(Instant.now())).toList();
    var money = moneyService.of(open.stream().map(Stop::getOrder).toList());
    open.forEach(visit -> {
      var order = visit.getOrder();
      var sums = money.get(order.getId());
      var due = sums.dueNow();
      notificationService.notifyUser(order.getCustomer(), MessageKind.return_planned, order, null, "Your clothes come back: " + order.getOrderNumber(),
          StopService.timeOf(visit) + ". " + visit.getDeliveryMan().getFullName() + " brings them. "
              + (due.signum() > 0 ? MoneyService.text(due) + " are due. Please have the exact cash ready, or use bKash."
              : sums.notChecked().signum() > 0 ? "We are still checking your bKash payment of " + MoneyService.text(sums.notChecked()) + "." : "Nothing is due."));
    });
  }
}
