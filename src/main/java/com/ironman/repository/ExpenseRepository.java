package com.ironman.repository;

import com.ironman.model.Expense;
import com.ironman.model.ExpenseKind;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ExpenseRepository extends JpaRepository<Expense, UUID> {

  /** Also what was struck out. */
  @EntityGraph(attributePaths = {"takenBy", "paidBy", "cashHolder", "struckBy"})
  List<Expense> findByBusinessDayBetweenOrderByPaidAtDesc(LocalDate from, LocalDate until);

  /** Every wage whose days touch these days. */
  @EntityGraph(attributePaths = {"takenBy", "paidBy"})
  List<Expense> findByKindAndStruckAtIsNullAndPeriodFromLessThanEqualAndPeriodToGreaterThanEqualOrderByPaidAtDesc(ExpenseKind kind, LocalDate until, LocalDate from);

  List<Expense> findTop12ByTakenByIdAndKindAndStruckAtIsNullOrderByPaidAtDesc(UUID person, ExpenseKind kind);
}
