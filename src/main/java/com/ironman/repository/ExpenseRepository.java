package com.ironman.repository;

import com.ironman.model.Expense;
import com.ironman.model.ExpenseKind;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface ExpenseRepository extends JpaRepository<Expense, UUID> {

  /** Also what was struck out. */
  @EntityGraph(attributePaths = {"takenBy", "paidBy", "cashHolder", "struckBy"})
  List<Expense> findByBusinessDayBetweenOrderByPaidAtDesc(LocalDate from, LocalDate until);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select e from Expense e where e.id = ?1")
  Optional<Expense> findForUpdate(UUID id);

  /** Every wage whose days touch these days. */
  @EntityGraph(attributePaths = {"takenBy", "paidBy"})
  List<Expense> findByKindAndStruckAtIsNullAndPeriodFromLessThanEqualAndPeriodToGreaterThanEqualOrderByPaidAtDesc(ExpenseKind kind, LocalDate until, LocalDate from);

  @EntityGraph(attributePaths = {"takenBy", "paidBy"})
  List<Expense> findTop12ByTakenByIdAndKindAndStruckAtIsNullOrderByPaidAtDesc(UUID person, ExpenseKind kind);
}
