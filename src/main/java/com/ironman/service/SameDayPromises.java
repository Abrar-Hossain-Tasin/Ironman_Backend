package com.ironman.service;

import com.ironman.config.ShopTime;
import com.ironman.model.LaundryOrder;
import com.ironman.repository.LaundryOrderRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Looks on the next morning whether everything came back that was promised for the day of the pickup. By day, so that nobody gets a message at night. */
@Slf4j
@Component
@RequiredArgsConstructor
public class SameDayPromises {
  private final LaundryOrderRepository orderRepository;
  private final SameDay sameDay;
  private final TransactionTemplate transaction;

  @Scheduled(cron = "0 20 8-21 * * *", zone = "${app.timezone}")
  public void run() {
    for (UUID id : orderRepository.findSameDayPromisesBefore(ShopTime.today())) {
      try {
        transaction.executeWithoutResult(work -> orderRepository.findForUpdate(id).filter(LaundryOrder::sameDayIsOpen).ifPresent(sameDay::dayIsOver));
      } catch (RuntimeException ex) {
        // Somebody else changed the order in this moment. The next hour looks again
        log.warn("The same-day promise of order {} is still open: {}", id, ex.getClass().getSimpleName());
      }
    }
  }
}
