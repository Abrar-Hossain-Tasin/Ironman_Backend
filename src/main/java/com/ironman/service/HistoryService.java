package com.ironman.service;

import com.ironman.dto.pricing.ChangeResponse;
import com.ironman.dto.user.AccountHistoryResponse;
import com.ironman.model.ChangeLogEntry;
import com.ironman.model.User;
import com.ironman.repository.ChangeLogRepository;
import com.ironman.repository.UserRepository;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Writes down who changed what and why, for things that have no history of their own. */
@Service
@RequiredArgsConstructor
public class HistoryService {
  private final ChangeLogRepository changes;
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
    User actor = principalService.currentUser();
    var entry = new ChangeLogEntry();
    entry.setChangedBy(actor.getId());
    entry.setActorRole(actor.getRole());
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
