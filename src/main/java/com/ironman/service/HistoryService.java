package com.ironman.service;

import com.ironman.model.ChangeLogEntry;
import com.ironman.model.User;
import com.ironman.repository.ChangeLogRepository;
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
  private final PrincipalService principalService;

  /**
   * Part of the transaction of the change itself: either both are saved or none.
   *
   * <p>Never give it a name, a phone number or an address, only that they changed. An entry stays for
   * ever, but a customer's data can be deleted.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void accountChanged(UUID account, String what, Object oldValue, Object newValue, String reason) {
    User actor = principalService.currentUser();
    var entry = new ChangeLogEntry();
    entry.setChangedBy(actor.getId());
    entry.setActorRole(actor.getRole());
    entry.setSubject("account");
    entry.setSubjectId(account.toString());
    entry.setWhat(what);
    entry.setOldValue(oldValue == null ? null : oldValue.toString());
    entry.setNewValue(newValue == null ? null : newValue.toString());
    entry.setReason(reason);
    changes.save(entry);
  }
}
