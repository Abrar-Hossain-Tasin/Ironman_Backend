package com.ironman.service;

import com.ironman.config.ShopTime;
import com.ironman.dto.delivery.LateTapResponse;
import com.ironman.dto.delivery.PhonesResponse;
import com.ironman.model.StopState;
import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.model.UserSession;
import com.ironman.repository.PhoneActionRepository;
import com.ironman.repository.StopRepository;
import com.ironman.repository.UserRepository;
import com.ironman.repository.UserSessionRepository;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The phones of the delivery men, as the office sees them: when each was last heard from, and what did not fit. */
@Service
@RequiredArgsConstructor
public class PhoneService {
  private final UserRepository userRepository;
  private final UserSessionRepository sessions;
  private final StopRepository stopRepository;
  private final PhoneActionRepository actions;

  @Transactional(readOnly = true)
  public PhonesResponse phones() {
    List<User> men = userRepository.findByRoleInOrderByFullName(List.of(UserRole.delivery_man)).stream().filter(User::isActive).toList();
    var heard = lastHeardFrom(men.stream().map(User::getId).toList());
    Map<UUID, Long> toCheck = actions.countToCheck().stream()
        .collect(Collectors.toMap(PhoneActionRepository.Waiting::getPerson, PhoneActionRepository.Waiting::getCount));
    return new PhonesResponse(men.stream().map(man -> {
      UserSession last = heard.get(man.getId());
      return new PhonesResponse.Phone(man.getId(), man.getFullName(), man.getPhone(), last == null ? null : last.getLastUsedAt(),
          last == null ? null : last.getAppVersion(), last == null ? null : last.getDevice(),
          stopRepository.countByDeliveryManIdAndStateInAndDayLessThanEqual(man.getId(), StopState.NOT_FINISHED, ShopTime.today()),
          toCheck.getOrDefault(man.getId(), 0L));
    }).toList(), actions.findToCheck().stream().map(LateTapResponse::from).toList());
  }

  /** The sign-in in the app that was used last, for everybody who has one. */
  @Transactional(readOnly = true)
  public Map<UUID, UserSession> lastHeardFrom(Collection<UUID> people) {
    return sessions.findInTheApp(people).stream()
        .collect(Collectors.toMap(session -> session.getUser().getId(), Function.identity(), (newer, older) -> newer));
  }
}
