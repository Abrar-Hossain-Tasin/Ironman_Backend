package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.dto.delivery.Tap;
import com.ironman.model.Stop;
import com.ironman.repository.PhoneActionRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Makes sure that a tap counts once, however often the phone sends it. */
@Service
@RequiredArgsConstructor
public class PhoneActionService {
  private final PhoneActionRepository actions;
  private final PrincipalService principalService;

  /**
   * Saved in the transaction of the work itself: either both are saved or none.
   *
   * @return false if this tap has already done its work
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public boolean isNew(Tap tap, String action, Stop stop) {
    UUID me = principalService.currentUser().getId();
    if (actions.saveOnce(tap.id(), me, action, stop.getOrder().getId(), stop.getId(), tap.when()) == 1) {
      return true;
    }
    actions.findById(tap.id())
        .filter(saved -> saved.getUserId().equals(me) && saved.getAction().equals(action) && stop.getId().equals(saved.getStopId()))
        .orElseThrow(() -> new BadRequestException("This entry belongs to another visit. Please load the page again."));
    return false;
  }
}
