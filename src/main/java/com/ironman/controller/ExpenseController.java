package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.identity.ListsResponse;
import com.ironman.dto.money.ExpenseRequest;
import com.ironman.dto.money.ExpenseResponse;
import com.ironman.dto.common.ReasonRequest;
import com.ironman.dto.money.StaffName;
import com.ironman.dto.money.WageRequest;
import com.ironman.dto.money.WageResponse;
import com.ironman.service.ExpenseService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Money that goes out. */
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class ExpenseController {
  private final ExpenseService expenseService;

  /** @param from and until: without them, today */
  @Needs(Right.EXPENSES)
  @GetMapping("/expenses")
  public List<ExpenseResponse> expenses(@RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate until) {
    return expenseService.between(from, until);
  }

  /** Everybody who works here, for "who took the money". */
  @Needs(Right.EXPENSES)
  @GetMapping("/expenses/people")
  public List<StaffName> people() {
    return expenseService.people();
  }

  /** What an expense can be for, from the list of the office. */
  @Needs(Right.EXPENSES)
  @GetMapping("/expenses/kinds")
  public List<ListsResponse.Word> kinds() {
    return expenseService.kinds();
  }

  @Needs(Right.EXPENSES)
  @PostMapping("/expenses")
  public ExpenseResponse add(@Valid @RequestBody ExpenseRequest request) {
    return expenseService.add(request);
  }

  @Needs(Right.EXPENSES)
  @PutMapping("/expenses/{id}/strike-out")
  public ExpenseResponse strikeOut(@PathVariable UUID id, @Valid @RequestBody ReasonRequest request) {
    return expenseService.strikeOut(id, request.reason());
  }

  @Needs(Right.SEE_PAY)
  @GetMapping("/wages")
  public List<WageResponse> wages(@RequestParam LocalDate from, @RequestParam LocalDate until) {
    return expenseService.wages(from, until);
  }

  @Needs(Right.EXPENSES)
  @PostMapping("/wages")
  public List<WageResponse> payWage(@Valid @RequestBody WageRequest request) {
    return expenseService.payWage(request);
  }
}
