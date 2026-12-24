package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.dto.pricing.SlotAvailabilityResponse;
import com.ironman.dto.pricing.SlotAvailabilityResponse.SlotRow;
import com.ironman.model.TimeWindow;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.TimeWindowRepository;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class SlotService {
  private static final ZoneId DHAKA = ZoneId.of("Asia/Dhaka");

  private final TimeWindowRepository timeWindowRepository;
  private final LaundryOrderRepository orderRepository;

  @Transactional(readOnly = true)
  public SlotAvailabilityResponse availability(LocalDate date) {
    if (date == null) {
      throw new BadRequestException("date is required");
    }
    if (date.isBefore(LocalDate.now(DHAKA))) {
      throw new BadRequestException("date cannot be in the past");
    }
    List<SlotRow> pickupRows = new ArrayList<>();
    List<SlotRow> deliveryRows = new ArrayList<>();
    for (TimeWindow window : timeWindowRepository.findByActiveTrueOrderByStartsAt()) {
      String slot = window.getStartsAt() + "-" + window.getEndsAt();
      pickupRows.add(row(slot, window.getMaxStops(), orderRepository.countActivePickupsForSlot(date, slot)));
      deliveryRows.add(row(slot, window.getMaxStops(), orderRepository.countActiveDeliveriesForSlot(date, slot)));
    }
    return new SlotAvailabilityResponse(date, pickupRows, deliveryRows);
  }

  private static SlotRow row(String slot, int capacity, long booked) {
    long remaining = Math.max(0L, capacity - booked);
    return new SlotRow(slot, capacity, booked, remaining, remaining == 0L);
  }
}
