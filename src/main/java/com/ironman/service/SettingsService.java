package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.config.Right;
import com.ironman.dto.money.StaffName;
import com.ironman.dto.pricing.AreaRequest;
import com.ironman.dto.pricing.AreaResponse;
import com.ironman.dto.pricing.AreasResponse;
import com.ironman.dto.pricing.ChangeResponse;
import com.ironman.dto.pricing.NumbersRequest;
import com.ironman.dto.pricing.NumbersResponse;
import com.ironman.dto.pricing.WindowRequest;
import com.ironman.model.Area;
import com.ironman.model.DiscountType;
import com.ironman.model.ShopSettings;
import com.ironman.model.TimeWindow;
import com.ironman.model.User;
import com.ironman.repository.AreaRepository;
import com.ironman.repository.ShopSettingsRepository;
import com.ironman.repository.TimeWindowRepository;
import com.ironman.repository.UserRepository;
import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What the shop decides about itself: areas, windows and all numbers. The limits of the shift lead are in {@link LimitsService}. */
@Service
@RequiredArgsConstructor
public class SettingsService {
  /** For the same day. More is a typing mistake. */
  private static final BigDecimal MOST_PERCENT = BigDecimal.valueOf(300);

  /** In minutes. */
  private static final int SHORTEST_WINDOW = 30;

  /** What stands in the history, and where to read it. */
  private static final Map<String, Function<ShopSettings, Object>> NUMBERS = new LinkedHashMap<>();

  static {
    NUMBERS.put("delivery_charge_on", numbers -> numbers.isDeliveryChargeOn() ? "on" : "off");
    NUMBERS.put("delivery_charge", numbers -> plain(numbers.getDeliveryCharge()));
    NUMBERS.put("free_delivery_from", numbers -> plain(numbers.getFreeDeliveryFrom()));
    NUMBERS.put("extra_trip_charge", numbers -> plain(numbers.getExtraTripCharge()));
    NUMBERS.put("same_day", numbers -> numbers.isSameDayOn() ? "on" : "off");
    NUMBERS.put("same_day_price", numbers -> numbers.getSameDayType() == DiscountType.percent ? plain(numbers.getSameDayValue()) + "%" : MoneyService.text(numbers.getSameDayValue()));
    NUMBERS.put("change_amount", numbers -> plain(numbers.getChangeAmount()));
    NUMBERS.put("credit_limit", numbers -> plain(numbers.getCreditLimit()));
    NUMBERS.put("credit_days", ShopSettings::getCreditDays);
    NUMBERS.put("loss_factor", ShopSettings::getLossFactor);
    NUMBERS.put("claim_hours", ShopSettings::getClaimHours);
    NUMBERS.put("answer_hours", ShopSettings::getAnswerHours);
    NUMBERS.put("search_hours", ShopSettings::getSearchHours);
    NUMBERS.put("door_wait_minutes", ShopSettings::getDoorWaitMinutes);
    NUMBERS.put("refund_days", ShopSettings::getRefundDays);
    NUMBERS.put("bkash_number", ShopSettings::getBkashNumber);
    NUMBERS.put("bkash_kind", ShopSettings::getBkashKind);
    NUMBERS.put("shop_phone", ShopSettings::getShopPhone);
    NUMBERS.put("shop_email", ShopSettings::getShopEmail);
    NUMBERS.put("phone_order_copy", ShopSettings::getPhoneOrderCopy);
    NUMBERS.put("pay_cuts", numbers -> numbers.isPayCutsAllowed() ? "on" : "off");
    NUMBERS.put("customers_see", numbers -> numbers.isCustomersSeeDeliveryMan() ? "on" : "off");
    NUMBERS.put("following", numbers -> numbers.isFollowingDeliveryMen() ? "on" : "off");
    NUMBERS.put("follow_hours", numbers -> textOf(numbers.getFollowFrom(), numbers.getFollowUntil()));
    NUMBERS.put("standing_minutes", ShopSettings::getStandingMinutes);
    NUMBERS.put("piece_limit", ShopSettings::getDefaultPieceLimit);
    NUMBERS.put("weekly_day_off", ShopSettings::getWeeklyDayOff);
    NUMBERS.put("same_day_pieces", ShopSettings::getSameDayPieces);
  }

  /** Whoever counts the money must not say where customers send it, or how much may be given away. A free pickup is what the owner promises. */
  private static final Set<String> ONLY_THE_OWNER = Set.of("delivery_charge_on", "credit_limit", "credit_days", "loss_factor", "claim_hours", "answer_hours", "search_hours", "door_wait_minutes", "refund_days", "bkash_number", "bkash_kind", "shop_phone", "shop_email", "pay_cuts");

  private final AreaRepository areaRepository;
  private final TimeWindowRepository windowRepository;
  private final ShopSettingsRepository shopSettingsRepository;
  private final UserRepository userRepository;
  private final PrincipalService principalService;
  private final RightsService rightsService;
  private final HistoryService historyService;

  // ── Areas and windows ────────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public List<AreaResponse> areas() {
    return areaRepository.findByActiveTrueOrderByDisplayOrderAscNameAsc().stream().map(AreaResponse::from).toList();
  }

  /** Only an area that the shop serves today. */
  public Area servedArea(UUID id) {
    return areaRepository.findById(id).filter(Area::isActive)
        .orElseThrow(() -> new BadRequestException("We do not come to this area yet. Please call us."));
  }

  /** For the office, with the areas and windows that are switched off. */
  @Transactional(readOnly = true)
  public AreasResponse areasAndWindows() {
    var areas = areaRepository.findAllByOrderByDisplayOrderAscNameAsc();
    var windows = windowRepository.findAllByOrderByStartsAt();
    Map<String, String> names = areas.stream().collect(Collectors.toMap(area -> area.getId().toString(), Area::getName));
    windows.forEach(window -> names.put(window.getId().toString(), textOf(window.getStartsAt(), window.getEndsAt())));
    return new AreasResponse(
        areas.stream().map(area -> new AreasResponse.Area(area.getId(), area.getName(), area.getNameBn(), idOf(area.getUsualDeliveryMan()), nameOf(area.getUsualDeliveryMan()),
            area.isActive(), area.getDisplayOrder())).toList(),
        windows.stream().map(window -> new AreasResponse.Window(window.getId(), window.getStartsAt().toString(), window.getEndsAt().toString(), window.getMaxStops(), window.isActive())).toList(),
        rightsService.whoDo(Right.DELIVER).stream().map(man -> new StaffName(man.getId(), man.getFullName())).toList(),
        historyService.last(Set.of("area", "window"), names));
  }

  /** Visits that are planned already stay with their delivery man. */
  @Transactional
  public AreasResponse saveArea(UUID id, AreaRequest request) {
    Area area = id == null ? new Area() : areaRepository.findById(id).orElseThrow(() -> new NotFoundException("Area not found"));
    if (areaRepository.existsWithName(request.name().trim(), request.nameBn().trim(), id == null ? new UUID(0, 0) : id)) {
      throw new BadRequestException("There is an area with this name already.");
    }
    User man = request.usualDeliveryManId() == null ? null : userRepository.findById(request.usualDeliveryManId())
        .filter(user -> rightsService.does(user, Right.DELIVER)).orElseThrow(() -> new NotFoundException("Delivery man not found"));
    Object[] before = {area.getName(), area.getNameBn(), nameOf(area.getUsualDeliveryMan()), id == null ? null : area.isActive()};
    area.setName(request.name().trim());
    area.setNameBn(request.nameBn().trim());
    area.setUsualDeliveryMan(man);
    area.setActive(request.served());
    area.setDisplayOrder(request.displayOrder());
    areaRepository.saveAndFlush(area);
    Object[] after = {area.getName(), area.getNameBn(), nameOf(man), area.isActive()};
    String[] what = {"name", "name_bn", "usual_delivery_man", "served"};
    for (int i = 0; i < what.length; i++) {
      historyService.changedIfOther("area", area.getId(), what[i], before[i], after[i], request.reason());
    }
    return areasAndWindows();
  }

  /** What is booked already stays, also if it is more than fits now, and also at its old time: other hours are a new row beside the old one. */
  @Transactional
  public AreasResponse saveWindow(int id, WindowRequest request) {
    TimeWindow window = windowRepository.findById(id).orElseThrow(() -> new NotFoundException("Time not found"));
    boolean otherHours = request.startsAt() != null && request.endsAt() != null
        && !(request.startsAt().equals(window.getStartsAt()) && request.endsAt().equals(window.getEndsAt()));
    if (request.offered()) {
      mustFit(otherHours ? request.startsAt() : window.getStartsAt(), otherHours ? request.endsAt() : window.getEndsAt(), window);
    }
    if (otherHours) {
      historyService.changed("window", id, "hours", textOf(window.getStartsAt(), window.getEndsAt()), textOf(request.startsAt(), request.endsAt()), request.reason().trim());
      window.setActive(false);
      windowRepository.flush();
      offer(request);
      return areasAndWindows();
    }
    historyService.changedIfOther("window", id, "visits", window.getMaxStops(), request.visits(), request.reason());
    historyService.changedIfOther("window", id, "offered", window.isActive(), request.offered(), request.reason());
    window.setMaxStops(request.visits());
    window.setActive(request.offered());
    windowRepository.flush();
    return areasAndWindows();
  }

  @Transactional
  public AreasResponse addWindow(WindowRequest request) {
    if (request.startsAt() == null || request.endsAt() == null) {
      throw new BadRequestException("Please choose when the time begins and ends.");
    }
    mustFit(request.startsAt(), request.endsAt(), null);
    offer(request);
    return areasAndWindows();
  }

  /** The row with these hours, if there was one before, or a new one. */
  private void offer(WindowRequest request) {
    TimeWindow window = windowRepository.findFirstByStartsAtAndEndsAt(request.startsAt(), request.endsAt()).orElseGet(() -> {
      var next = new TimeWindow();
      next.setId(windowRepository.findHighestId() + 1);
      next.setStartsAt(request.startsAt());
      next.setEndsAt(request.endsAt());
      return next;
    });
    window.setMaxStops(request.visits());
    window.setActive(request.offered());
    windowRepository.saveAndFlush(window);
    historyService.changed("window", window.getId(), "offered", null, request.offered(), request.reason().trim());
  }

  /** Customers choose one of them, so two never lie over each other. */
  private void mustFit(LocalTime from, LocalTime until, TimeWindow besides) {
    if (until.isBefore(from.plusMinutes(SHORTEST_WINDOW)) || from.plusMinutes(SHORTEST_WINDOW).isBefore(from)) {
      throw new BadRequestException("A time has to be at least half an hour long, and end on the same day.");
    }
    windowRepository.findByActiveTrueOrderByStartsAt().stream().filter(other -> other != besides && other.getStartsAt().isBefore(until) && other.getEndsAt().isAfter(from))
        .findFirst().ifPresent(other -> {
          throw new BadRequestException("This lies over another time: " + textOf(other.getStartsAt(), other.getEndsAt()) + ". Please change that one first.");
        });
  }

  private static String textOf(LocalTime from, LocalTime until) {
    return from + " to " + until;
  }

  // ── Numbers ──────────────────────────────────────────────────────────────────

  /** Delivery charge, limits and the like, as they are today. */
  @Transactional(readOnly = true)
  public ShopSettings numbers() {
    return shopSettingsRepository.findTopByOrderByVersionDesc()
        .orElseThrow(() -> new IllegalStateException("shop_settings is empty"));
  }

  @Transactional(readOnly = true)
  public NumbersResponse numbersForTheOffice() {
    return NumbersResponse.from(numbers(), changes(NUMBERS.keySet()));
  }

  @Transactional
  public NumbersResponse changeNumbers(NumbersRequest request) {
    if (request.sameDayType() == DiscountType.percent && request.sameDayValue().compareTo(MOST_PERCENT) > 0) {
      throw new BadRequestException("The extra price for the same day is at most " + MOST_PERCENT + " percent.");
    }
    ShopSettings before = numbers();
    ShopSettings after = change(request.reason(), next -> {
      next.setDeliveryChargeOn(request.deliveryChargeOn());
      next.setDeliveryCharge(request.deliveryCharge());
      next.setFreeDeliveryFrom(request.freeDeliveryFrom());
      next.setExtraTripCharge(request.extraTripCharge());
      next.setSameDayOn(request.sameDayOn());
      next.setSameDayType(request.sameDayType());
      next.setSameDayValue(request.sameDayValue());
      next.setChangeAmount(request.changeAmount());
      next.setCreditLimit(request.creditLimit());
      next.setCreditDays(request.creditDays());
      next.setLossFactor(request.lossFactor());
      next.setClaimHours(orBefore(request.claimHours(), before.getClaimHours()));
      next.setAnswerHours(orBefore(request.answerHours(), before.getAnswerHours()));
      next.setSearchHours(orBefore(request.searchHours(), before.getSearchHours()));
      next.setDoorWaitMinutes(orBefore(request.doorWaitMinutes(), before.getDoorWaitMinutes()));
      next.setRefundDays(orBefore(request.refundDays(), before.getRefundDays()));
      next.setBkashNumber(isEmpty(request.bkashNumber()) ? null : PhoneNumbers.required(request.bkashNumber()));
      next.setBkashKind(request.bkashKind());
      next.setShopPhone(isEmpty(request.shopPhone()) ? null : phone(request.shopPhone()));
      next.setShopEmail(isEmpty(request.shopEmail()) ? null : request.shopEmail().trim().toLowerCase());
      next.setPhoneOrderCopy(request.phoneOrderCopy() == null ? before.getPhoneOrderCopy() : request.phoneOrderCopy());
      next.setPayCutsAllowed(request.payCutsAllowed());
    });
    if (!principalService.may(Right.SHOP_NUMBERS) && ONLY_THE_OWNER.stream().anyMatch(what -> isOther(before, after, what))) {
      throw new BadRequestException("Only the owner changes whether the delivery is free, the phone numbers, the e-mail address, the credits, the rules for reports, lost pieces and refunds, and the cuts from a pay.");
    }
    return numbersForTheOffice();
  }

  /** A new version. Orders keep the one they were booked with. If two people do this at once, the database refuses the second one. */
  ShopSettings change(String reason, Consumer<ShopSettings> what) {
    ShopSettings before = numbers();
    ShopSettings next = before.next(principalService.currentUser(), reason.trim());
    what.accept(next);
    if (NUMBERS.keySet().stream().noneMatch(name -> isOther(before, next, name))) {
      throw new BadRequestException("Nothing is different.");
    }
    return shopSettingsRepository.saveAndFlush(next);
  }

  /** The versions beside each other. Every line is one number that became another one. */
  List<ChangeResponse> changes(Set<String> wanted) {
    var versions = shopSettingsRepository.findTop40ByOrderByVersionDesc();
    var changes = new ArrayList<ChangeResponse>();
    for (int i = 0; i + 1 < versions.size(); i++) {
      ShopSettings now = versions.get(i);
      ShopSettings before = versions.get(i + 1);
      NUMBERS.keySet().stream().filter(wanted::contains).filter(what -> isOther(before, now, what)).forEach(what ->
          changes.add(new ChangeResponse(now.getChangedAt(), now.getChangedBy() == null ? "The system" : now.getChangedBy().getFullName(), "numbers", null, what,
              text(NUMBERS.get(what).apply(before)), text(NUMBERS.get(what).apply(now)), now.getReason())));
    }
    return changes.stream().limit(30).toList();
  }

  private static boolean isOther(ShopSettings one, ShopSettings two, String what) {
    return !Objects.equals(NUMBERS.get(what).apply(one), NUMBERS.get(what).apply(two));
  }

  private static String plain(BigDecimal amount) {
    return amount.stripTrailingZeros().toPlainString();
  }

  private static String text(Object value) {
    return value == null ? null : value.toString();
  }

  private static int orBefore(Integer wanted, int before) {
    return wanted == null ? before : wanted;
  }

  private static boolean isEmpty(String typed) {
    return typed == null || typed.isBlank();
  }

  /** The shop can also have a number that is not a mobile one. */
  private static String phone(String typed) {
    String digits = PhoneNumbers.plainDigits(typed);
    if (PhoneNumbers.clean(typed) == null && !digits.matches("\\+?\\d{5,15}")) {
      throw new BadRequestException("This is not a phone number.");
    }
    return PhoneNumbers.clean(typed) == null ? digits : PhoneNumbers.clean(typed);
  }

  private static UUID idOf(User user) {
    return user == null ? null : user.getId();
  }

  private static String nameOf(User user) {
    return user == null ? null : user.getFullName();
  }
}
