package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.claim.DecisionsResponse;
import com.ironman.dto.claim.PayCutDecisionRequest;
import com.ironman.dto.claim.PayCutRequest;
import com.ironman.dto.claim.PayCutResponse;
import com.ironman.dto.claim.ProblemResponse;
import com.ironman.dto.order.OrderResponse;
import com.ironman.dto.shop.FindingRequest;
import com.ironman.service.ConditionService;
import com.ironman.service.PayCutService;
import com.ironman.service.ProblemService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The problems of the day, and the decisions that only the owner makes. */
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class ProblemController {
  private final ProblemService problemService;
  private final PayCutService payCutService;
  private final ConditionService conditionService;

  @Needs(Right.PROBLEMS)
  @GetMapping("/problems")
  public List<ProblemResponse> problems() {
    return problemService.all();
  }

  /** Somebody has called the customer about a piece on which something was found during the work. */
  @Needs(Right.PROBLEMS)
  @PostMapping("/pieces/{id}/told")
  public OrderResponse tell(@PathVariable UUID id, @Valid @RequestBody FindingRequest request) {
    return conditionService.tell(id, request);
  }

  @Needs(Right.DECIDE)
  @GetMapping("/decisions")
  public DecisionsResponse decisions() {
    return problemService.forTheOwner();
  }

  @Needs(Right.SEE_PAY)
  @GetMapping("/pay-cuts")
  public List<PayCutResponse> payCuts() {
    return payCutService.all();
  }

  @Needs(Right.DECIDE)
  @PostMapping("/pay-cuts")
  public PayCutResponse openPayCut(@Valid @RequestBody PayCutRequest request) {
    return payCutService.open(request);
  }

  @Needs(Right.DECIDE)
  @PutMapping("/pay-cuts/{id}")
  public PayCutResponse decidePayCut(@PathVariable UUID id, @Valid @RequestBody PayCutDecisionRequest request) {
    return payCutService.decide(id, request);
  }
}
