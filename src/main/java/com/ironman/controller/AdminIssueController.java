package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.claim.IssueResponse;
import com.ironman.dto.claim.SolutionRequest;
import com.ironman.dto.shop.TextRequest;
import com.ironman.service.IssueService;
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

/** Reports of customers, and lost pieces. The office proposes, the owner decides. */
@RestController
@RequestMapping("/api/v1/admin/issues")
@RequiredArgsConstructor
public class AdminIssueController {
  private final IssueService issueService;

  @Needs(Right.CLAIMS)
  @GetMapping
  public List<IssueResponse> all() {
    return issueService.all();
  }

  @Needs(Right.CLAIMS)
  @PostMapping("/{id}/question")
  public IssueResponse ask(@PathVariable UUID id, @Valid @RequestBody TextRequest request) {
    return issueService.ask(id, request.text());
  }

  @Needs(Right.CLAIMS)
  @PutMapping("/{id}/proposal")
  public IssueResponse propose(@PathVariable UUID id, @Valid @RequestBody SolutionRequest request) {
    return issueService.propose(id, request);
  }

  @Needs(Right.DECIDE)
  @PutMapping("/{id}/decision")
  public IssueResponse decide(@PathVariable UUID id, @Valid @RequestBody SolutionRequest request) {
    return issueService.decide(id, request);
  }

  @Needs(Right.DECIDE)
  @PutMapping("/{id}/withdraw")
  public IssueResponse withdraw(@PathVariable UUID id, @Valid @RequestBody TextRequest request) {
    return issueService.withdraw(id, request.text());
  }
}
