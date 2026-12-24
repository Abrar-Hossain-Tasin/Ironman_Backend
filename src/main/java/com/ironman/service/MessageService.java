package com.ironman.service;

import com.ironman.config.ShopTime;
import com.ironman.dto.message.MessageResponse;
import com.ironman.dto.message.MessagesResponse;
import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.model.MessageWay;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.OutboxMessageRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What the office sees of the messages: every text, whether it went out, and whom somebody has to call. */
@Service
@RequiredArgsConstructor
public class MessageService {
  private static final Limit ONE_DAY = Limit.of(1000);

  private final OutboxMessageRepository messages;
  private final LaundryOrderRepository orderRepository;
  private final MessageSender messageSender;
  private final PrincipalService principalService;

  @Transactional(readOnly = true)
  public MessagesResponse ofDay(LocalDate wanted) {
    LocalDate day = wanted == null ? ShopTime.today() : wanted;
    return new MessagesResponse(day, messages.findForTheOffice().stream().map(MessageResponse::from).toList(),
        messages.findByCreatedAtBetweenOrderByCreatedAtDesc(ShopTime.startOf(day), ShopTime.startOf(day.plusDays(1)), ONE_DAY).stream()
            .map(MessageResponse::from).toList(),
        Stream.of(MessageWay.values()).filter(way -> !messageSender.isLive(way)).toList());
  }

  @Transactional(readOnly = true)
  public List<MessageResponse> ofOrder(UUID orderId) {
    if (!orderRepository.existsById(orderId)) {
      throw new NotFoundException("Order not found");
    }
    return messages.findByOrderIdOrderByCreatedAtDesc(orderId).stream().map(MessageResponse::from).toList();
  }

  /** Somebody called the person, or told it in another way. */
  @Transactional
  public MessageResponse told(UUID id) {
    var message = messages.findById(id).orElseThrow(() -> new NotFoundException("Message not found"));
    if (!message.isForTheOffice()) {
      throw new BadRequestException("Nobody has to do anything about this message any more.");
    }
    message.isToldBy(principalService.currentUser());
    return MessageResponse.from(message);
  }
}
