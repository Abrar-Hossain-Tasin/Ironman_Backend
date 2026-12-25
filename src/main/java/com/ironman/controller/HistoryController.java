package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.history.HistoryResponse;
import com.ironman.service.HistoryService;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Who changed what. Nobody can change or delete an entry. */
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class HistoryController {
  private final HistoryService historyService;

  @Needs(Right.HISTORY)
  @GetMapping("/history")
  public HistoryResponse search(@RequestParam LocalDate from, @RequestParam LocalDate to, @RequestParam(defaultValue = "") String subject,
      @RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "0") int page) {
    return historyService.search(from, to, subject, q, page);
  }

  @Needs(Right.SEE_ALL_ORDERS)
  @GetMapping("/orders/{id}/history")
  public List<HistoryResponse.Entry> ofOrder(@PathVariable UUID id) {
    return historyService.ofOrder(id);
  }
}
