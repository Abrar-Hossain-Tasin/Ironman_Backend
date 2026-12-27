package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.Right;
import com.ironman.config.ShopTime;
import com.ironman.dto.history.HistoryResponse;
import com.ironman.dto.pricing.ChangeResponse;
import com.ironman.dto.user.AccountHistoryResponse;
import com.ironman.model.ChangeLogEntry;
import com.ironman.model.User;
import com.ironman.repository.ChangeLogRepository;
import com.ironman.repository.ChangesRepository;
import com.ironman.repository.UserRepository;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Writes down who changed what and why, for things that have no history of their own. */
@Service
@RequiredArgsConstructor
public class HistoryService {
  private static final int PAGE = 50;

  private final ChangeLogRepository changes;
  private final ChangesRepository allChanges;
  private final UserRepository userRepository;
  private final PrincipalService principalService;

  /**
   * Part of the transaction of the change itself: either both are saved or none.
   *
   * <p>Never give it a name, a phone number or an address, only that they changed. An entry stays for
   * ever, but a customer's data can be deleted.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void changed(String subject, Object id, String what, Object oldValue, Object newValue, String reason) {
    orderChanged(null, subject, id, what, oldValue, newValue, reason);
  }

  /** The same for something that belongs to an order, so that the page of the order can show it. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void orderChanged(UUID order, String subject, Object id, String what, Object oldValue, Object newValue, String reason) {
    write(principalService.currentUser(), order, subject, id, what, oldValue, newValue, reason);
  }

  /** Nobody did it: a timer, or a rule of the shop. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void changedByItself(UUID order, String subject, Object id, String what, Object oldValue, Object newValue, String reason) {
    write(null, order, subject, id, what, oldValue, newValue, reason);
  }

  private void write(User actor, UUID order, String subject, Object id, String what, Object oldValue, Object newValue, String reason) {
    var entry = new ChangeLogEntry();
    entry.setChangedBy(actor == null ? null : actor.getId());
    entry.setActorRole(actor == null ? null : actor.getRole());
    entry.setSubject(subject);
    entry.setSubjectId(id.toString());
    entry.setOrderId(order);
    entry.setWhat(what);
    entry.setOldValue(oldValue == null ? null : oldValue.toString());
    entry.setNewValue(newValue == null ? null : newValue.toString());
    entry.setReason(reason);
    changes.save(entry);
  }

  /** Nothing is written down if it is the same as before. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void changedIfOther(String subject, Object id, String what, Object oldValue, Object newValue, String reason) {
    if (!Objects.equals(oldValue, newValue)) {
      changed(subject, id, what, oldValue, newValue, reason.trim());
    }
  }

  public void accountChanged(UUID account, String what, Object oldValue, Object newValue, String reason) {
    changed("account", account, what, oldValue, newValue, reason);
  }

  /**
   * The last changes of these subjects, the newest first.
   *
   * @param names of what was changed, by its id
   */
  @Transactional(readOnly = true)
  public List<ChangeResponse> last(Set<String> subjects, Map<String, String> names) {
    var entries = changes.findTop30BySubjectInOrderByIdDesc(subjects);
    var people = namesOf(entries);
    return entries.stream().map(entry -> new ChangeResponse(entry.getChangedAt(), people.getOrDefault(entry.getChangedBy(), "The system"), entry.getSubject(),
        names.getOrDefault(entry.getSubjectId(), entry.getSubjectId()), entry.getWhat(), entry.getOldValue(), entry.getNewValue(), entry.getReason())).toList();
  }

  /** @param to the last day, also inside */
  @Transactional(readOnly = true)
  public HistoryResponse search(LocalDate from, LocalDate to, String subject, String words, int page) {
    if (to.isBefore(from)) {
      throw new BadRequestException("The last day comes before the first one.");
    }
    String text = words.isBlank() ? "" : "%" + words.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    var found = allChanges.search(ShopTime.startOf(from), ShopTime.startOf(to.plusDays(1)), Right.ACCOUNT_HISTORY.allows(principalService.currentUser().getRole()),
        subject.trim(), text, PageRequest.of(Math.max(0, page), PAGE));
    return new HistoryResponse(found.getContent().stream().map(HistoryResponse.Entry::from).toList(), found.getNumber(), PAGE, found.getTotalElements());
  }

  /** Everything that happened with one order, the oldest first. */
  @Transactional(readOnly = true)
  public List<HistoryResponse.Entry> ofOrder(UUID order) {
    return allChanges.findOfOrder(order).stream().map(HistoryResponse.Entry::from).toList();
  }

  private Map<UUID, String> namesOf(List<ChangeLogEntry> entries) {
    Map<UUID, String> names = new HashMap<>();
    userRepository.findAllById(entries.stream().map(ChangeLogEntry::getChangedBy).filter(Objects::nonNull).distinct().toList())
        .forEach(user -> names.put(user.getId(), user.getFullName()));
    return names;
  }

  /** The newest first, with the names of today. */
  @Transactional(readOnly = true)
  public List<AccountHistoryResponse.Change> ofAccount(UUID account) {
    var entries = changes.findTop50BySubjectAndSubjectIdOrderByIdDesc("account", account.toString());
    var names = namesOf(entries);
    return entries.stream()
        .map(entry -> new AccountHistoryResponse.Change(entry.getChangedAt(), names.getOrDefault(entry.getChangedBy(), "The system"),
            entry.getWhat(), entry.getOldValue(), entry.getNewValue(), entry.getReason()))
        .toList();
  }
}
