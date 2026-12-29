package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.dto.message.OwnerMessageChoice;
import com.ironman.model.MessageKind;
import com.ironman.model.OwnerMessage;
import com.ironman.repository.OwnerMessageRepository;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Each owner says which kinds of messages about the work of the others shall come. */
@Service
@RequiredArgsConstructor
public class OwnerMessages {
  /** What the office and the accounts get as well. The rest, for example what only the owner decides, always comes. */
  private static final List<MessageKind> TO_CHOOSE = List.of(
      MessageKind.booked, MessageKind.new_time, MessageKind.cancelled, MessageKind.stopped,
      MessageKind.visits, MessageKind.nobody_home, MessageKind.not_paid, MessageKind.count, MessageKind.late_tap, MessageKind.no_place,
      MessageKind.pieces, MessageKind.stain, MessageKind.bag, MessageKind.ready, MessageKind.complaint,
      MessageKind.to_check, MessageKind.payment_not_found, MessageKind.payment, MessageKind.give_back, MessageKind.credit, MessageKind.cash, MessageKind.staff_pay);

  private final OwnerMessageRepository repository;
  private final PrincipalService principalService;

  @Transactional(readOnly = true)
  public List<OwnerMessageChoice> mine() {
    UUID me = principalService.currentUser().getId();
    return TO_CHOOSE.stream().map(kind -> new OwnerMessageChoice(kind, wants(me, kind))).toList();
  }

  @Transactional
  public List<OwnerMessageChoice> choose(OwnerMessageChoice choice) {
    if (!TO_CHOOSE.contains(choice.kind())) {
      throw new BadRequestException("This message always comes.");
    }
    repository.saveAndFlush(new OwnerMessage(principalService.currentUser().getId(), choice.kind(), choice.wanted()));
    return mine();
  }

  /** A new order comes every few minutes and needs nothing from the owner, so it comes only if the owner wants it. */
  boolean wants(UUID owner, MessageKind kind) {
    return !TO_CHOOSE.contains(kind) || repository.findById(new OwnerMessage.Key(owner, kind)).map(OwnerMessage::isWanted).orElse(kind != MessageKind.booked);
  }
}
