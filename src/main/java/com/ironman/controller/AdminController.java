package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.common.ReportSummaryResponse;
import com.ironman.dto.order.AssignmentResponse;
import com.ironman.dto.order.ReviewResponse;
import com.ironman.dto.user.UserSummary;
import com.ironman.model.UserRole;
import com.ironman.service.AdminService;
import com.ironman.service.ReportService;
import com.ironman.service.ReviewService;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class AdminController {
  private final AdminService adminService;
  private final ReviewService reviewService;
  private final ReportService reportService;

  @Needs(Right.PLAN_WORK)
  @GetMapping("/assignments")
  public List<AssignmentResponse> assignments() {
    return adminService.assignments();
  }

  @Needs(Right.STAFF_ACCOUNTS)
  @GetMapping("/staff")
  public List<UserSummary> staff(@RequestParam(required = false) UserRole role) {
    return adminService.staff(role);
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
