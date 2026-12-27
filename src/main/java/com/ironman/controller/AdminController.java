package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.auth.RoleRequest;
import com.ironman.dto.auth.RolesResponse;
import com.ironman.dto.common.ReportSummaryResponse;
import com.ironman.dto.order.ReviewResponse;
import com.ironman.dto.user.UserSummary;
import com.ironman.service.ReportService;
import com.ironman.service.ReviewService;
import com.ironman.service.RoleService;
import com.ironman.service.StaffService;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class AdminController {
  private final StaffService staffService;
  private final RoleService roleService;
  private final ReviewService reviewService;
  private final ReportService reportService;

  @Needs(Right.STAFF_ACCOUNTS)
  @GetMapping("/staff")
  public List<UserSummary> staff(@RequestParam(required = false) String role) {
    return staffService.list(role);
  }

  @Needs(Right.STAFF_ACCOUNTS)
  @GetMapping("/roles")
  public RolesResponse roles() {
    return roleService.roles();
  }

  @Needs(Right.ADMIN_ACCOUNTS)
  @PostMapping("/roles")
  public RolesResponse newRole(@Valid @RequestBody RoleRequest request) {
    return roleService.save(null, request);
  }

  @Needs(Right.ADMIN_ACCOUNTS)
  @PutMapping("/roles/{id}")
  public RolesResponse changeRole(@PathVariable UUID id, @Valid @RequestBody RoleRequest request) {
    return roleService.save(id, request);
  }

  @Needs(Right.STAFF_ACCOUNTS)
  @GetMapping("/staff/{id}/reviews")
  public List<ReviewResponse> staffReviews(@PathVariable UUID id) {
    return reviewService.forStaff(id);
  }

  @Needs(Right.STAFF_ACCOUNTS)
  @GetMapping("/staff/{id}/rating")
  public Double staffRating(@PathVariable UUID id) {
    return reviewService.averageForStaff(id);
  }

  /**
   * Aggregated dashboard rollup. `window` is in days; defaults to 30, clamped
   * server-side to 1..365.
   */
  @Needs(Right.REPORTS)
  @GetMapping("/reports/summary")
  public ReportSummaryResponse reportsSummary(@RequestParam(defaultValue = "30") int window) {
    return reportService.summary(window);
  }
}
