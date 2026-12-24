package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.order.OrderNoteRequest;
import com.ironman.dto.order.OrderNoteResponse;
import com.ironman.dto.order.OrderResponse;
import com.ironman.model.OrderStatus;
import com.ironman.service.OrderService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/orders")
@RequiredArgsConstructor
public class AdminOrderController {
  private final OrderService orderService;

  @Needs(Right.SEE_ALL_ORDERS)
  @GetMapping
  public List<OrderResponse> orders(@RequestParam(required = false) OrderStatus status) {
    return orderService.listAdmin(status);
  }

  @Needs(Right.SEE_ALL_ORDERS)
  @GetMapping("/{id}/notes")
  public List<OrderNoteResponse> notes(@PathVariable UUID id) {
    return orderService.notes(id);
  }

  @Needs(Right.PLAN_WORK)
  @PostMapping("/{id}/notes")
  public OrderNoteResponse addNote(@PathVariable UUID id, @Valid @RequestBody OrderNoteRequest request) {
    return orderService.addNote(id, request.body());
  }
}
