package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.ShopTime;
import com.ironman.dto.pricing.DayResponse;
import com.ironman.model.ShopDay;
import com.ironman.model.TimeWindow;
import com.ironman.repository.ShopDayRepository;
import com.ironman.repository.ShopDayRepository.PiecesOfADay;
import com.ironman.repository.StopRepository;
import com.ironman.repository.TimeWindowRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** When the shop comes, and how much room is left. */
@Service
@RequiredArgsConstructor
public class SlotService {
  /** Nobody books further ahead than this. */
  static final int DAYS_AHEAD = 30;

  private final TimeWindowRepository timeWindowRepository;
  private final ShopDayRepository shopDayRepository;
  private final StopRepository stopRepository;
  private final SettingsService settingsService;

  /** The database counts again when an order is saved. This is only for choosing. */
  @Transactional(readOnly = true)
  public List<DayResponse> days(LocalDate from, int count) {
    LocalDate today = ShopTime.today();
    LocalDate first = from == null || from.isBefore(today) ? today : from;
    LocalDate last = Stream.of(first.plusDays(Math.max(1, Math.min(DAYS_AHEAD + 1, count)) - 1L), today.plusDays(DAYS_AHEAD))
        .min(LocalDate::compareTo).get();
    if (last.isBefore(first)) {
      return List.of();
    }
    var numbers = settingsService.numbers();
    var windows = timeWindowRepository.findByActiveTrueOrderByStartsAt();
    Map<LocalDate, ShopDay> known = shopDayRepository.findByDayBetween(first, last).stream()
        .collect(Collectors.toMap(ShopDay::getDay, Function.identity()));
    Map<LocalDate, Long> pieces = shopDayRepository.findBookedPieces(first, last).stream()
        .collect(Collectors.toMap(PiecesOfADay::getDay, PiecesOfADay::getPieces));
    Map<LocalDate, Long> sameDay = !numbers.isSameDayOn() ? Map.of() : shopDayRepository.findSameDayPieces(first, last).stream()
        .collect(Collectors.toMap(PiecesOfADay::getDay, PiecesOfADay::getPieces));
    Map<String, Long> taken = new HashMap<>();
    stopRepository.findTakenPlaces(first, last).forEach(row -> taken.put(row.getDay() + "/" + row.getWindow(), row.getTaken()));

    return first.datesUntil(last.plusDays(1)).map(day -> {
      ShopDay saved = known.get(day);
      boolean open = saved != null ? saved.isOpen() : numbers.isUsuallyOpen(day);
      int limit = saved != null ? saved.getPieceLimit() : numbers.getDefaultPieceLimit();
      long left = Math.max(0, limit - pieces.getOrDefault(day, 0L));
      long sameDayLeft = numbers.isSameDayOn() ? Math.min(left, Math.max(0, numbers.getSameDayPieces() - sameDay.getOrDefault(day, 0L))) : 0;
      return new DayResponse(day, open, saved == null ? null : saved.getClosedNote(), left, sameDayLeft,
          !open ? List.of() : windows.stream().filter(window -> !hasBegun(day, window))
              .map(window -> new DayResponse.Window(window.getId(), window.getStartsAt().toString(), window.getEndsAt().toString(),
                  Math.max(0, window.getMaxStops() - taken.getOrDefault(day + "/" + window.getId(), 0L))))
              .toList());
    }).toList();
  }

  /** A window that can still be chosen for this day. Whether there is room, the database decides. */
  TimeWindow window(LocalDate day, Integer id) {
    TimeWindow window = timeWindowRepository.findById(id).filter(TimeWindow::isActive)
        .orElseThrow(() -> new BadRequestException("We do not come at this time. Please choose another one."));
    if (hasBegun(day, window)) {
      throw new BadRequestException("This time has already begun. Please choose a later one.");
    }
    if (day.isAfter(ShopTime.today().plusDays(DAYS_AHEAD))) {
      throw new BadRequestException("Please choose a day in the next " + DAYS_AHEAD + " days.");
    }
    return window;
  }

  private static boolean hasBegun(LocalDate day, TimeWindow window) {
    return !ShopTime.at(day, window.getStartsAt()).isAfter(Instant.now());
  }
}
