package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.KeptTapException;
import com.ironman.dto.delivery.Tap;
import com.ironman.model.PhoneAction;
import com.ironman.model.Stop;
import com.ironman.model.ToCheck;
import com.ironman.repository.PhoneActionRepository;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Makes sure that a tap counts once, however often the phone sends it. */
@Service
@RequiredArgsConstructor
public class PhoneActionService {
  private static final TypeReference<Map<String, Object>> FIELDS = new TypeReference<>() {};

  private final PhoneActionRepository actions;
  private final PrincipalService principalService;
  private final JsonMapper jsonMapper;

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
    PhoneAction before = actions.findById(tap.id())
        .filter(saved -> saved.getUser().getId().equals(me) && saved.getAction().equals(action)
            && saved.getStop() != null && stop.getId().equals(saved.getStop().getId()))
        .orElseThrow(() -> new BadRequestException("This entry belongs to another visit. Please load the page again."));
    if (!before.isWasDone()) {
      throw new KeptTapException(before.reason());
    }
    return false;
  }

  /** This very tap has done its work at this visit before. */
  boolean hasDone(Tap tap, Stop stop) {
    return actions.findById(tap.id()).filter(saved -> saved.isWasDone() && saved.getStop() != null && stop.getId().equals(saved.getStop().getId())).isPresent();
  }

  /** The step is done, but the phone showed something else than we have here. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void lookAtIt(Tap tap, Object request, String reason) {
    actions.findById(tap.id()).orElseThrow().lookAtIt(ToCheck.total_differs, fields(request), reason);
  }

  /** Everything that was typed, as the phone sent it. */
  Map<String, Object> fields(Object request) {
    return jsonMapper.convertValue(request, FIELDS);
  }
}
