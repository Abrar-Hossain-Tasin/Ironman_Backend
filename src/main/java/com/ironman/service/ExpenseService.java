package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.config.ShopTime;
import com.ironman.dto.money.ExpenseRequest;
import com.ironman.dto.money.ExpenseResponse;
import com.ironman.dto.money.StaffName;
import com.ironman.dto.money.WageRequest;
import com.ironman.dto.money.WageResponse;
import com.ironman.model.Expense;
import com.ironman.model.ExpenseKind;
import com.ironman.model.MessageKind;
import com.ironman.model.MoneyPlace;
import com.ironman.model.PayCut;
import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.repository.ExpenseRepository;
import com.ironman.repository.PayCutRepository;
import com.ironman.repository.PieceCheckRepository;
import com.ironman.repository.UserRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Money that goes out: soap, petrol, wages. Each with an amount, a reason and the name of the person who took it. */
@Service
@RequiredArgsConstructor
public class ExpenseService {
  private static final int MOST_DAYS = 100;
  private static final Set<MoneyPlace> PAID_FROM = EnumSet.of(MoneyPlace.shop_cash, MoneyPlace.bkash, MoneyPlace.owner);

  private final PrincipalService principalService;
  private final ExpenseRepository expenseRepository;
  private final UserRepository userRepository;
  private final PieceCheckRepository checkRepository;
  private final PayCutRepository payCutRepository;
  private final CashService cashService;
  private final NotificationService notificationService;

  @Transactional(readOnly = true)
  public List<ExpenseResponse> between(LocalDate from, LocalDate until) {
    LocalDate last = until == null ? ShopTime.today() : until;
    return expenseRepository.findByBusinessDayBetweenOrderByPaidAtDesc(from == null ? last : from, last).stream().map(ExpenseResponse::from).toList();
  }

  @Transactional(readOnly = true)
  public List<StaffName> people() {
    return userRepository.findByRoleInOrderByFullName(UserRole.STAFF).stream().filter(User::isActive).map(user -> new StaffName(user.getId(), user.getFullName())).toList();
  }

  @Transactional
  public ExpenseResponse add(ExpenseRequest request) {
    if (request.kind() == ExpenseKind.wage || request.kind() == ExpenseKind.shortage) {
      throw new BadRequestException(request.kind() == ExpenseKind.wage ? "Wages have a page of their own, because they belong to days." : "Only the owner takes missing cash off a name.");
    }
    var expense = new Expense();
    if (request.takenById() != null) {
      User person = staff(request.takenById());
      expense.setTakenBy(person);
      expense.setTakenByName(person.getFullName());
    } else if (request.takenByName() != null && !request.takenByName().isBlank()) {
      expense.setTakenByName(request.takenByName().trim());
    } else {
      throw new BadRequestException("Who took the money? Please write a name.");
    }
    expense.setKind(request.kind());
    expense.setDescription(request.description().trim());
    return pay(expense, request.amount(), request.paidFrom());
  }

  /** The wrong entry stays in the list, and the money is back where it was. */
  @Transactional
  public ExpenseResponse strikeOut(UUID id, String reason) {
    cashService.lock(ShopTime.today());
    Expense expense = expenseRepository.findById(id).orElseThrow(() -> new NotFoundException("Entry not found"));
    if (expense.getStruckAt() != null) {
      throw new BadRequestException("This entry is struck out already.");
    }
    if (expense.getKind() == ExpenseKind.shortage) {
      throw new BadRequestException("The owner has decided this. It cannot be struck out.");
    }
    expense.strikeOut(principalService.currentUser(), reason.trim());
    expenseRepository.flush();
    return ExpenseResponse.from(expense);
  }

  // ── Wages ────────────────────────────────────────────────────────────────────

  /** Everybody who works here, with what is paid for these days. For the ironers also what they have earned. */
  @Transactional(readOnly = true)
  public List<WageResponse> wages(LocalDate from, LocalDate until) {
    checkDays(from, until);
    var counts = checkRepository.count(from, until, null).stream().collect(Collectors.groupingBy(PieceCheckRepository.IronedOnADay::getIroner));
    var paid = expenseRepository.findByKindAndStruckAtIsNullAndPeriodFromLessThanEqualAndPeriodToGreaterThanEqualOrderByPaidAtDesc(ExpenseKind.wage, until, from).stream()
        .collect(Collectors.groupingBy(wage -> wage.getTakenBy().getId()));
    var cuts = payCutRepository.findCutsBetween(ShopTime.startOf(from), ShopTime.startOf(until.plusDays(1))).stream()
        .collect(Collectors.groupingBy(cut -> cut.getWorker().getId(), Collectors.reducing(BigDecimal.ZERO, PayCut::getCutAmount, BigDecimal::add)));
    return userRepository.findByRoleInOrderByFullName(UserRole.STAFF).stream()
        .filter(user -> counts.containsKey(user.getId()) || cuts.containsKey(user.getId()) || paid.containsKey(user.getId()) || user.isActive() && user.getRole() != UserRole.owner)
        .map(user -> wageOf(user, from, until, counts, paid, cuts.getOrDefault(user.getId(), BigDecimal.ZERO))).toList();
  }

  private static WageResponse wageOf(User user, LocalDate from, LocalDate until, Map<UUID, List<PieceCheckRepository.IronedOnADay>> counts, Map<UUID, List<Expense>> paid,
                                     BigDecimal cut) {
    var days = counts.getOrDefault(user.getId(), List.of());
    var wages = paid.getOrDefault(user.getId(), List.of());
    boolean byPiece = user.getRole() == UserRole.ironer || !days.isEmpty();
    BigDecimal earned = days.stream().map(PieceCheckRepository.IronedOnADay::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
    return new WageResponse(user.getId(), user.getFullName(), user.getRole(), byPiece ? days.stream().mapToLong(PieceCheckRepository.IronedOnADay::getCounted).sum() : null,
        byPiece ? earned : null, days.stream().mapToLong(PieceCheckRepository.IronedOnADay::getWithoutRate).sum(), cut,
        byPiece ? earned.subtract(cut).subtract(sum(wages.stream().filter(wage -> isInside(wage.getPeriodFrom(), wage.getPeriodTo(), from, until)).toList())) : null, wages.stream().map(WageResponse.Paid::from).toList());
  }

  /**
   * Nobody is paid twice for a day. An ironer gets at most what is counted and not paid yet, so days that are paid can lie
   * inside the new ones. For a wage that is typed, nothing is counted, so only exactly the same days can get a second part.
   */
  @Transactional
  public List<WageResponse> payWage(WageRequest request) {
    LocalDate from = request.from();
    LocalDate until = request.until();
    checkDays(from, until);
    if (until.isAfter(ShopTime.today())) {
      throw new BadRequestException("Wages are written down for days that are over.");
    }
    User person = staff(request.personId());
    if (person.getId().equals(principalService.currentUser().getId())) {
      throw new BadRequestException("Somebody else has to write down your own wage, for example the owner.");
    }
    cashService.lock(ShopTime.today());
    WageResponse now = wages(from, until).stream().filter(wage -> wage.personId().equals(person.getId())).findFirst()
        .orElseThrow(() -> new NotFoundException("Person not found"));
    now.paid().stream().filter(paid -> !(now.left() == null ? paid.from().equals(from) && paid.until().equals(until)
        : isInside(paid.from(), paid.until(), from, until))).findFirst().ifPresent(paid -> {
      throw new BadRequestException(person.getFullName() + " was paid for " + ShopTime.text(paid.from()) + " to " + ShopTime.text(paid.until())
          + " already. Please choose " + (now.left() == null ? "exactly these days, or other ones." : "days that begin at " + ShopTime.text(paid.from()) + ", or after them."));
    });
    if (now.left() != null && request.amount().compareTo(now.left()) > 0) {
      throw new BadRequestException("Only " + MoneyService.text(now.left().max(BigDecimal.ZERO)) + " are counted for these days and not paid yet.");
    }
    var wage = new Expense();
    wage.setKind(ExpenseKind.wage);
    wage.setDescription(request.note() == null || request.note().isBlank() ? ShopTime.text(from) + " to " + ShopTime.text(until) : request.note().trim());
    wage.setTakenBy(person);
    wage.setTakenByName(person.getFullName());
    wage.setPeriodFrom(from);
    wage.setPeriodTo(until);
    pay(wage, request.amount(), request.paidFrom());
    if (person.getPasswordHash() != null) { // a washer without a screen could not read it
      notificationService.notifyUser(person, MessageKind.wage, null, wage.getId(), "Your pay: " + MoneyService.text(request.amount()), "For " + ShopTime.text(from) + " to " + ShopTime.text(until)
          + ", written down by " + wage.getPaidBy().getFullName() + ". Open My account and tap I got it, or I did not get it.");
    }
    return wages(from, until);
  }

  /** The last pays of the person who asks. */
  @Transactional(readOnly = true)
  public List<WageResponse.Paid> myWages() {
    return expenseRepository.findTop12ByTakenByIdAndKindAndStruckAtIsNullOrderByPaidAtDesc(principalService.currentUser().getId(), ExpenseKind.wage).stream()
        .map(WageResponse.Paid::from).toList();
  }

  /** "I got it" is the signature. "I did not get it" goes to the accounts admin and the owner at once, and it stays in the list. */
  @Transactional
  public List<WageResponse.Paid> answerWage(UUID id, boolean received, String note) {
    User me = principalService.currentUser();
    Expense wage = expenseRepository.findForUpdate(id).filter(one -> one.getKind() == ExpenseKind.wage && one.getStruckAt() == null && one.getTakenBy().getId().equals(me.getId()))
        .orElseThrow(() -> new NotFoundException("Pay not found"));
    if (wage.getReceivedAt() != null) {
      throw new BadRequestException("You have said already that you got it. Please talk to the owner.");
    }
    if (received) {
      wage.setReceivedAt(Instant.now());
    } else if (wage.getNotReceivedAt() == null) {
      wage.setNotReceivedAt(Instant.now());
      wage.setNotReceived(note == null || note.isBlank() ? "I did not get it" : note.trim());
      notificationService.notifyAccounts(MessageKind.staff_pay, null, null, me.getFullName() + " did not get the pay",
          MoneyService.text(wage.getAmount()) + " for " + ShopTime.text(wage.getPeriodFrom()) + " to " + ShopTime.text(wage.getPeriodTo()) + ", written down by "
              + wage.getPaidBy().getFullName() + ": " + wage.getNotReceived());
    }
    expenseRepository.flush();
    return myWages();
  }

  // ── Small steps ──────────────────────────────────────────────────────────────

  private ExpenseResponse pay(Expense expense, BigDecimal amount, MoneyPlace from) {
    if (!PAID_FROM.contains(from)) {
      throw new BadRequestException("Money goes out of the shop's cash, of bKash, or from the owner.");
    }
    cashService.lock(ShopTime.today());
    cashService.mustBeThere(from, amount);
    expense.setAmount(amount);
    expense.setPaidFrom(from);
    expense.setPaidBy(principalService.currentUser());
    return ExpenseResponse.from(expenseRepository.saveAndFlush(expense));
  }

  private User staff(UUID id) {
    return userRepository.findById(id).filter(user -> user.getRole() != UserRole.customer).orElseThrow(() -> new NotFoundException("Person not found"));
  }

  private static BigDecimal sum(List<Expense> wages) {
    return wages.stream().map(Expense::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  private static boolean isInside(LocalDate first, LocalDate last, LocalDate from, LocalDate until) {
    return !first.isBefore(from) && !last.isAfter(until);
  }

  private static void checkDays(LocalDate from, LocalDate until) {
    if (from.isAfter(until) || from.plusDays(MOST_DAYS).isBefore(until)) {
      throw new BadRequestException("Please choose at most " + MOST_DAYS + " days.");
    }
  }
}
