package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.common.ApiMessage;
import com.ironman.dto.common.NotificationResponse;
import com.ironman.dto.message.OwnerMessageChoice;
import com.ironman.service.NotificationService;
import com.ironman.service.OwnerMessages;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
@Needs(Right.OWN_ACCOUNT)
public class NotificationController {
  private final NotificationService notificationService;
  private final OwnerMessages ownerMessages;

  /** @param language what the page shows now. Nothing: the language of the account */
  @GetMapping
  public List<NotificationResponse> mine(@RequestParam(required = false) String language) {
    return notificationService.mine(language);
  }

  /** Which kinds of messages come to this owner. */
  @GetMapping("/choices")
  @Needs(Right.ADMIN_ACCOUNTS)
  public List<OwnerMessageChoice> choices() {
    return ownerMessages.mine();
  }

  @PutMapping("/choices")
  @Needs(Right.ADMIN_ACCOUNTS)
  public List<OwnerMessageChoice> choose(@Valid @RequestBody OwnerMessageChoice choice) {
    return ownerMessages.choose(choice);
  }

  @PutMapping("/{id}/read")
  public NotificationResponse read(@PathVariable UUID id) {
    return notificationService.markRead(id);
  }

  @PutMapping("/read-all")
  public ApiMessage readAll() {
    notificationService.markAllRead();
    return new ApiMessage("All notifications marked read");
  }
}
