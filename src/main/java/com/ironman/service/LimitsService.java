package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.config.ShopTime;
import com.ironman.dto.pricing.ChangeResponse;
import com.ironman.dto.pricing.DayLimitRequest;
import com.ironman.dto.pricing.LimitsResponse;
import com.ironman.dto.pricing.ServiceDaysRequest;
import com.ironman.dto.pricing.UsualLimitRequest;
import com.ironman.model.MessageKind;
import com.ironman.model.OrderStatus;
import com.ironman.model.ServiceCategory;
import com.ironman.model.ShopDay;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.ServiceCategoryRepository;
import com.ironman.repository.ShopDayRepository;
import com.ironman.repository.ShopDayRepository.PiecesOfADay;
import com.ironman.repository.StopRepository;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What the shop can finish: pieces for each day, days for each service, and when it is closed. What is promised already stays promised. */
@Service
@RequiredArgsConstructor
public class LimitsService {
  /** Holidays are known long before. */
  private static final int DAYS_TO_CHANGE = 366;

  private final ShopDayRepository dayRepository;
  private final StopRepository stopRepository;
  private final LaundryOrderRepository orderRepository;
  private final ServiceCategoryRepository serviceRepository;
  private final SettingsService settingsService;
  private final HistoryService historyService;
  private final NotificationService notificationService;

  /** The days that can be booked, and every later one that somebody has changed. */
  @Transactional(readOnly = true)
  public LimitsResponse limits() {
    var numbers = settingsService.numbers();
    LocalDate today = ShopTime.today();
    LocalDate last = today.plusDays(SlotService.DAYS_AHEAD);
    Map<LocalDate, ShopDay> known = dayRepository.findByDayBetween(today, today.plusDays(DAYS_TO_CHANGE)).stream().collect(Collectors.toMap(ShopDay::getDay, Function.identity()));
    Map<LocalDate, Long> pieces = dayRepository.findBookedPieces(today, today.plusDays(DAYS_TO_CHANGE)).stream().collect(Collectors.toMap(PiecesOfADay::getDay, PiecesOfADay::getPieces));
    Map<LocalDate, Long> sameDay = dayRepository.findSameDayPieces(today, today.plusDays(DAYS_TO_CHANGE)).stream().collect(Collectors.toMap(PiecesOfADay::getDay, PiecesOfADay::getPieces));
    Map<LocalDate, Long> visits = stopRepository.findTakenPlaces(today, today.plusDays(DAYS_TO_CHANGE)).stream()
        .collect(Collectors.groupingBy(StopRepository.TakenPlaces::getDay, Collectors.summingLong(StopRepository.TakenPlaces::getTaken)));
    var days = Stream.concat(today.datesUntil(last.plusDays(1)), known.keySet().stream().filter(day -> day.isAfter(last)).sorted()).map(day -> {
      ShopDay saved = known.get(day);
      return new LimitsResponse.Day(day, saved != null ? saved.isOpen() : numbers.isUsuallyOpen(day), saved == null ? null : saved.getClosedNote(),
          saved != null ? saved.getPieceLimit() : numbers.getDefaultPieceLimit(), pieces.getOrDefault(day, 0L), sameDay.getOrDefault(day, 0L), visits.getOrDefault(day, 0L));
    }).toList();
    var services = serviceRepository.findByActiveTrueOrderByDisplayOrderAscNameAsc();
    var names = services.stream().collect(Collectors.toMap(service -> service.getId().toString(), ServiceCategory::getName));
    var changes = Stream.concat(historyService.last(Set.of("day", "service"), names).stream(), settingsService.changes(Set.of("piece_limit", "weekly_day_off", "same_day_pieces")).stream())
        .sorted(Comparator.comparing(ChangeResponse::at).reversed()).limit(20).toList();
    return new LimitsResponse(days, services.stream().map(service -> new LimitsResponse.Service(service.getId(), service.getName(), service.getServiceDays(), service.getSameDayHours())).toList(),
        numbers.getDefaultPieceLimit(), numbers.getWeeklyDayOff(), numbers.isSameDayOn(), numbers.getSameDayPieces(), changes);
  }

  /** A smaller limit takes nothing away from people who have booked. A closed day with visits is told to the office, because they have to be moved. */
  @Transactional
  public LimitsResponse changeDay(LocalDate day, DayLimitRequest request) {
    LocalDate today = ShopTime.today();
    if (day.isBefore(today) || day.isAfter(today.plusDays(DAYS_TO_CHANGE))) {
      throw new BadRequestException("Please choose a day from today on, at most a year ahead.");
    }
    dayRepository.open(day);
    ShopDay shopDay = dayRepository.findForUpdate(day).orElseThrow(() -> new NotFoundException("Day not found"));
    String note = request.open() || request.note() == null || request.note().isBlank() ? null : request.note().trim();
    boolean closes = shopDay.isOpen() && !request.open();
    boolean less = request.open() && request.limit() < shopDay.getPieceLimit();
    historyService.changedIfOther("day", day, "piece_limit", shopDay.getPieceLimit(), request.limit(), request.reason());
    historyService.changedIfOther("day", day, "open", shopDay.isOpen(), request.open(), request.reason());
    shopDay.setPieceLimit(request.limit());
    shopDay.setOpen(request.open());
    shopDay.setClosedNote(note);
    dayRepository.flush();
    long visits = stopRepository.findTakenPlaces(day, day).stream().mapToLong(StopRepository.TakenPlaces::getTaken).sum();
    if (closes && visits > 0) {
      notificationService.notifyAdmins(MessageKind.visits, null, null, ShopTime.text(day) + " is closed now",
          visits + (visits == 1 ? " visit is" : " visits are") + " planned on this day. Please move " + (visits == 1 ? "it" : "them") + " on the page Plan visits. Reason: " + Bangla.typed(request.reason()));
    }
    long promised = dayRepository.findBookedPieces(day, day).stream().mapToLong(PiecesOfADay::getPieces).sum();
    if (less && promised > request.limit()) {
      notificationService.notifyAdmins(MessageKind.visits, null, null, (promised - request.limit()) + " too many on " + ShopTime.text(day),
          promised + " pieces are promised, and the shop can finish " + request.limit() + ". Please ask customers whether their clothes can come later. Reason: " + Bangla.typed(request.reason()));
    }
    return limits();
  }

  /** Only for new bookings. If it takes longer now, the office hears which orders were promised with the shorter time. */
  @Transactional
  public LimitsResponse changeService(UUID id, ServiceDaysRequest request) {
    int days = request.days();
    String reason = request.reason();
    ServiceCategory service = serviceRepository.findById(id).orElseThrow(() -> new NotFoundException("Service not found"));
    if (request.sameDayHours() != null) {
      Integer hours = request.sameDayHours() == 0 ? null : request.sameDayHours();
      historyService.changedIfOther("service", id, "same_day_hours", service.getSameDayHours(), hours, reason);
      service.setSameDayHours(hours);
    }
    historyService.changedIfOther("service", id, "service_days", service.getServiceDays(), days, reason);
    var waiting = days > service.getServiceDays() ? orderRepository.findNotReadyWith(id, OrderStatus.NOT_READY) : List.<String>of();
    if (!waiting.isEmpty()) {
      notificationService.notifyAdmins(MessageKind.visits, null, null, service.getName() + " needs " + days + " days now",
          "These orders with it are not ready yet and keep their day. Please look whether they can: " + String.join(", ", waiting.stream().limit(20).toList())
              + (waiting.size() > 20 ? " and " + (waiting.size() - 20) + " more" : "") + ". Reason: " + Bangla.typed(reason));
    }
    service.setServiceDays(days);
    serviceRepository.flush();
    return limits();
  }

  /** Counts for every day that nobody has changed on its own. Days with visits stay open: somebody has to close them by hand. */
  @Transactional
  public LimitsResponse changeUsual(UsualLimitRequest request) {
    if (request.sameDayPieces() != null && request.sameDayPieces() > request.limit()) {
      throw new BadRequestException("The pieces for the same day are a part of the day, so they cannot be more than the " + request.limit() + " pieces of a day.");
    }
    int before = settingsService.numbers().getDefaultPieceLimit();
    boolean otherDayOff = !Objects.equals(settingsService.numbers().getWeeklyDayOff(), request.weeklyDayOff());
    settingsService.change(request.reason(), next -> {
      next.setDefaultPieceLimit(request.limit());
      next.setWeeklyDayOff(request.weeklyDayOff());
      next.setSameDayPieces(request.sameDayPieces() != null ? request.sameDayPieces() : Math.min(next.getSameDayPieces(), request.limit()));
    });
    dayRepository.takeOverLimit(ShopTime.today(), before, request.limit());
    if (otherDayOff) {
      dayRepository.takeOverDayOff(ShopTime.today(), request.weeklyDayOff() == null ? -1 : request.weeklyDayOff());
    }
    return limits();
  }
}
