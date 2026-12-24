package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.message.MessageResponse;
import com.ironman.dto.message.MessagesResponse;
import com.ironman.service.MessageService;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The messages that went out, and those that somebody has to take care of. */
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class AdminMessageController {
  private final MessageService messageService;

  /** @param day without it, today */
  @Needs(Right.CUSTOMERS)
  @GetMapping("/messages")
  public MessagesResponse ofDay(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate day) {
    return messageService.ofDay(day);
  }

  @Needs(Right.SEE_ALL_ORDERS)
  @GetMapping("/orders/{id}/messages")
  public List<MessageResponse> ofOrder(@PathVariable UUID id) {
    return messageService.ofOrder(id);
  }

  @Needs(Right.CUSTOMERS)
  @PutMapping("/messages/{id}/told")
  public MessageResponse told(@PathVariable UUID id) {
    return messageService.told(id);
  }
}
