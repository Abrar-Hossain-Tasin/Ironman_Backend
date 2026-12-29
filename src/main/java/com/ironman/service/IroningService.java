package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.config.Right;
import com.ironman.config.ShopTime;
import com.ironman.dto.money.WageResponse;
import com.ironman.dto.shop.CorrectCheckRequest;
import com.ironman.dto.shop.IroningCountResponse;
import com.ironman.dto.shop.IroningRateRequest;
import com.ironman.dto.shop.IroningRateResponse;
import com.ironman.model.CheckResult;
import com.ironman.model.ClothingType;
import com.ironman.model.ExpenseKind;
import com.ironman.model.IroningRate;
import com.ironman.model.PartStep;
import com.ironman.model.PieceCheck;
import com.ironman.model.User;
import com.ironman.repository.ClothingTypeRepository;
import com.ironman.repository.ExpenseRepository;
import com.ironman.repository.IroningRateRepository;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.PieceCheckRepository;
import com.ironman.repository.PieceCheckRepository.IronedOnADay;
import com.ironman.repository.PieceCheckRepository.PaidForAType;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What the ironers are paid for: the pieces that the packer accepted, times the rate of that moment. */
@Service
@RequiredArgsConstructor
public class IroningService {
  private static final int MOST_DAYS = 100;

  private final PrincipalService principalService;
  private final PieceCheckRepository checkRepository;
  private final IroningRateRepository rateRepository;
  private final ClothingTypeRepository clothingTypeRepository;
  private final LaundryOrderRepository orderRepository;
  private final ExpenseRepository expenseRepository;
  private final ShopFloorService shopFloorService;
  private final HistoryService historyService;

  // ── The count ────────────────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public List<IroningCountResponse> all(LocalDate from, LocalDate until) {
    return count(from, until, null, principalService.may(Right.SEE_PAY));
  }

  /** The own count with the own pay, so that it can be compared with the notebook every evening. */
  @Transactional(readOnly = true)
  public IroningCountResponse mine(LocalDate from, LocalDate until) {
    User me = principalService.currentUser();
    var paid = expenseRepository.findTop12ByTakenByIdAndKindAndStruckAtIsNullOrderByPaidAtDesc(me.getId(), ExpenseKind.WAGE).stream().map(WageResponse.Paid::from).toList();
    return count(from, until, me.getId(), true).stream().findFirst()
        .map(one -> new IroningCountResponse(one.ironerId(), one.ironer(), one.pieces(), one.sentBack(), one.amount(), one.withoutRate(), one.atThePacker(), one.days(), one.lines(), paid))
        .orElseGet(() -> new IroningCountResponse(me.getId(), me.getFullName(), 0, 0, BigDecimal.ZERO, 0, atThePacker().getOrDefault(me.getId(), 0L), List.of(), List.of(), paid));
  }

  private List<IroningCountResponse> count(LocalDate from, LocalDate until, UUID ironer, boolean withPay) {
    LocalDate last = until == null ? ShopTime.today() : until;
    LocalDate first = from == null ? last.withDayOfMonth(1) : from;
    if (first.isAfter(last) || first.plusDays(MOST_DAYS).isBefore(last)) {
      throw new BadRequestException("Please choose at most " + MOST_DAYS + " days.");
    }
    var atThePacker = atThePacker();
    var lines = !withPay ? Map.<UUID, List<IroningCountResponse.Line>>of() : checkRepository.countByType(first, last, ironer).stream().collect(Collectors.groupingBy(PaidForAType::getIroner,
        Collectors.mapping(type -> new IroningCountResponse.Line(type.getClothing(), type.getPieces(), type.getRate(),
            type.getRate() == null ? null : type.getRate().multiply(BigDecimal.valueOf(type.getPieces()))), Collectors.toList())));
    return checkRepository.count(first, last, ironer).stream().collect(Collectors.groupingBy(IronedOnADay::getIroner, LinkedHashMap::new, Collectors.toList())).values().stream()
        .map(days -> new IroningCountResponse(days.get(0).getIroner(), days.get(0).getName(), days.stream().mapToLong(IronedOnADay::getCounted).sum(),
            days.stream().mapToLong(IronedOnADay::getSentBack).sum(),
            withPay ? days.stream().map(IronedOnADay::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add) : null,
            days.stream().mapToLong(IronedOnADay::getWithoutRate).sum(), atThePacker.getOrDefault(days.get(0).getIroner(), 0L),
            days.stream().map(day -> new IroningCountResponse.Day(day.getDay(), day.getCounted(), day.getSentBack(), withPay ? day.getAmount() : null)).toList(),
            lines.getOrDefault(days.get(0).getIroner(), List.of()), List.of()))
        .sorted(Comparator.comparing(IroningCountResponse::ironer)).toList();
  }

  /** What is ironed and waits for the check. An evening without it never fits the notebook. */
  private Map<UUID, Long> atThePacker() {
    return orderRepository.findWithPartAt(PartStep.final_check).stream().flatMap(order -> order.getParts().stream()).filter(part -> part.getStep() == PartStep.final_check)
        .flatMap(part -> part.piecesTogether().stream()).filter(piece -> piece.getAcceptedAt() == null && piece.ironedBy() != null)
        .collect(Collectors.groupingBy(piece -> piece.ironedBy().getId(), Collectors.counting()));
  }

  /** Piece by piece, to compare with the notebook. An ironer sees only the own ones. */
  @Transactional(readOnly = true)
  public List<IroningCountResponse.Check> ofDay(UUID ironer, LocalDate day) {
    User me = principalService.currentUser();
    boolean withPay = ironer == null || principalService.may(Right.SEE_PAY);
    List<IroningRate> rates = withPay ? rateRepository.findByOrderByEffectiveFromDesc() : List.of();
    return checkRepository.findOfDay(ironer == null ? me.getId() : ironer, day == null ? ShopTime.today() : day).stream()
        .map(check -> new IroningCountResponse.Check(check.getId(), check.getCheckedAt(), check.getPiece().getOrder().getOrderNumber(), check.getPiece().getTagNumber(),
            PieceService.nameOf(check.getPiece().getItem()), check.getResult() == CheckResult.accepted, check.getReason(), check.getIronerAtFault(),
            check.getCheckedBy().getFullName(), payOf(check, rates), check.getStruckReason())).toList();
  }

  /** The same rule as the view ironing_pay. */
  private static BigDecimal payOf(PieceCheck check, List<IroningRate> rates) {
    if (check.getStruckAt() != null || Boolean.TRUE.equals(check.getIronerAtFault())) {
      return null;
    }
    return rates.stream().filter(rate -> rate.getClothingType().getId().equals(check.getPiece().getItem().getClothingType().getId())
            && !rate.getEffectiveFrom().isAfter(check.getCheckedAt()) && (rate.getEffectiveTo() == null || rate.getEffectiveTo().isAfter(check.getCheckedAt())))
        .findFirst().map(IroningRate::getRate).orElse(null);
  }

  /** The old entry is struck out and entered again, so both stay readable. */
  @Transactional
  public void correct(long id, CorrectCheckRequest request) {
    PieceCheck old = checkRepository.findById(id).filter(check -> check.getIroner() != null).orElseThrow(() -> new NotFoundException("Entry not found"));
    if (old.getStruckAt() != null) {
      throw new BadRequestException("This entry was corrected already.");
    }
    User ironer = request.ironerId() == null ? old.getIroner() : shopFloorService.ironer(request.ironerId());
    Boolean atFault = old.getResult() == CheckResult.accepted ? null : request.atFault() == null ? old.getIronerAtFault() : request.atFault();
    if (ironer.getId().equals(old.getIroner().getId()) && Objects.equals(atFault, old.getIronerAtFault())) {
      throw new BadRequestException("This is how it was entered already.");
    }
    old.strike(principalService.currentUser(), request.reason().trim());
    checkRepository.flush();
    var right = new PieceCheck(old.getPiece(), old.getResult(), old.getCheckedBy(), old.getCheckedAt());
    right.setRound(old.getRound());
    right.setIroner(ironer);
    right.setSendTo(old.getSendTo());
    right.setReason(old.getReason());
    right.setIronerAtFault(atFault);
    checkRepository.save(right);
  }

  // ── The rates ────────────────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public List<IroningRateResponse> rates() {
    var all = rateRepository.findByOrderByEffectiveFromDesc().stream().collect(Collectors.groupingBy(rate -> rate.getClothingType().getId()));
    return clothingTypeRepository.findAll().stream().filter(ClothingType::isActive).sorted(Comparator.comparing(ClothingType::getDisplayOrder)).map(type -> {
      List<IroningRate> rates = all.getOrDefault(type.getId(), List.of());
      IroningRate now = rates.stream().filter(rate -> rate.getEffectiveTo() == null).findFirst().orElse(null);
      return new IroningRateResponse(type.getId(), type.getName(), now == null ? null : now.getRate(), now == null ? null : now.getEffectiveFrom(),
          rates.stream().map(rate -> new IroningRateResponse.Old(rate.getRate(), rate.getEffectiveFrom(), rate.getEffectiveTo(), rate.getSetBy().getFullName(), rate.getReason())).toList());
    }).toList();
  }

  /** What was ironed before keeps its old rate. Only for days that have none yet, a rate can begin in the past. */
  @Transactional
  public List<IroningRateResponse> setRate(UUID clothingTypeId, IroningRateRequest request) {
    ClothingType type = clothingTypeRepository.findById(clothingTypeId).orElseThrow(() -> new NotFoundException("Cloth type not found"));
    Instant now = Instant.now();
    Instant from = request.from() == null || request.from().equals(ShopTime.today()) && hasRate(type) ? now : ShopTime.startOf(request.from());
    IroningRate before = rateRepository.findByClothingTypeIdAndEffectiveToIsNull(clothingTypeId).orElse(null);
    if (from.isAfter(now)) {
      throw new BadRequestException("A rate begins today at the latest.");
    }
    Instant first = rateRepository.findFirstByClothingTypeIdOrderByEffectiveFrom(clothingTypeId).map(IroningRate::getEffectiveFrom).orElse(null);
    boolean fillsTheGap = first != null && from.isBefore(first);
    if (before != null && !fillsTheGap) {
      if (from.isBefore(now)) {
        throw new BadRequestException("There is a rate for this time already, and work that was counted with it. A new one begins now.");
      }
      before.setEffectiveTo(from);
      rateRepository.flush();
    }
    var rate = new IroningRate();
    rate.setClothingType(type);
    rate.setRate(request.rate());
    rate.setEffectiveFrom(from);
    rate.setEffectiveTo(fillsTheGap ? first : null);
    rate.setSetBy(principalService.currentUser());
    rate.setReason(request.reason().trim());
    rateRepository.save(rate);
    historyService.changed("cloth_type", type.getId(), "ironing_rate", before == null ? null : before.getRate(), request.rate(), request.reason().trim());
    rateRepository.flush();
    return rates();
  }

  private boolean hasRate(ClothingType type) {
    return rateRepository.findByClothingTypeIdAndEffectiveToIsNull(type.getId()).isPresent();
  }
}
