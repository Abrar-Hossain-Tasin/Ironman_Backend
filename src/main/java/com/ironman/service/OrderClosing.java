package com.ironman.service;

import com.ironman.model.OrderStatus;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.OrderMoneyRepository;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Closes orders when the time for a report is over and nothing is open any more. After that nothing changes in them. */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderClosing {
  private final OrderMoneyRepository moneyRepository;
  private final LaundryOrderRepository orderRepository;
  private final OrderSteps orderSteps;
  private final TransactionTemplate transaction;

  @Scheduled(cron = "0 10 * * * *", zone = "${app.timezone}")
  public void run() {
    for (UUID id : moneyRepository.findReadyToClose()) {
      try {
        transaction.executeWithoutResult(work -> orderRepository.findForUpdate(id).filter(order -> order.getStatus() == OrderStatus.delivered)
            .ifPresent(order -> orderSteps.to(order, OrderStatus.closed, null, Instant.now(), null)));
      } catch (RuntimeException ex) {
        // Something was reported or paid back a moment ago. The next hour looks again
        log.warn("Order {} stays open: {}", id, ex.getClass().getSimpleName());
      }
    }
  }
}
