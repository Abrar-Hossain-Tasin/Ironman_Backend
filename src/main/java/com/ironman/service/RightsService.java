package com.ironman.service;

import com.ironman.config.Right;
import com.ironman.config.WorkList;
import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.model.WorkRole;
import com.ironman.repository.UserRepository;
import com.ironman.repository.WorkRoleRepository;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What a person may do: the work of all their roles together, and what the owner gave only to them. It is read anew with
 * every request, so a change works at once.
 */
@Service
@RequiredArgsConstructor
public class RightsService {
  private static final Set<Right> EVERYBODY_WHO_WORKS_HERE = Set.of(Right.OWN_ACCOUNT, Right.OWN_PAY);

  private final WorkRoleRepository workRoleRepository;
  private final UserRepository userRepository;

  /** @param work what the roles say. The owner may do everything, but does only what stands there: nobody waits for an owner who never irons */
  public record Worker(User user, List<WorkRole> roles, Set<Right> work) {
    public boolean does(Right right) {
      return work.contains(right);
    }

    /** Only the owner gives such work, and changes such an account. */
    public boolean isOnlyForTheOwner() {
      return user.getRole() == UserRole.owner || WorkList.isOnlyFromTheOwner(work);
    }
  }

  /** What this person may do. */
  @Transactional(readOnly = true)
  public Set<Right> of(User user) {
    if (user.getRole() == UserRole.customer || user.getRole() == UserRole.owner) {
      return Right.standardOf(user.getRole());
    }
    var rights = EnumSet.copyOf(EVERYBODY_WHO_WORKS_HERE);
    rights.addAll(WorkList.withWhatItBrings(worker(user).work()));
    return rights;
  }

  @Transactional(readOnly = true)
  public Worker worker(User user) {
    return worker(user, workRoleRepository.findOf(user.getId(), user.getRole()));
  }

  /** The same for an account that is loaded or made in this transaction, with what was just changed on it. */
  Worker now(User user) {
    var roles = new ArrayList<>(user.getMoreRoles());
    workRoleRepository.findByStandard(user.getRole()).ifPresent(roles::add);
    return worker(user, roles);
  }

  /** Everybody who works here, by name, also the accounts that are switched off. */
  @Transactional(readOnly = true)
  public List<Worker> staff() {
    Map<UserRole, WorkRole> standard = workRoleRepository.findAll().stream().filter(role -> role.getStandard() != null)
        .collect(Collectors.toMap(WorkRole::getStandard, Function.identity()));
    return userRepository.findStaff().stream().map(user -> {
      var roles = new ArrayList<>(user.getMoreRoles());
      if (standard.containsKey(user.getRole())) {
        roles.add(standard.get(user.getRole()));
      }
      return worker(user, roles);
    }).toList();
  }

  /** Active people with at least one of these in their work. */
  @Transactional(readOnly = true)
  public List<User> whoDo(Right... rights) {
    return staff().stream().filter(worker -> worker.user().isActive() && Arrays.stream(rights).anyMatch(worker::does)).map(Worker::user).toList();
  }

  /** Whether somebody can be given this work now. */
  @Transactional(readOnly = true)
  public boolean does(User user, Right right) {
    return user.isActive() && user.getRole() != UserRole.customer && worker(user).does(right);
  }

  private static Worker worker(User user, Collection<WorkRole> roles) {
    var work = WorkList.known(user.getExtraRights());
    roles.forEach(role -> work.addAll(role.work()));
    // The standard ones first, in the order of UserRole
    return new Worker(user, roles.stream().sorted(Comparator.comparing(WorkRole::getStandard, Comparator.nullsLast(Comparator.naturalOrder()))
        .thenComparing(WorkRole::shownName)).toList(), work);
  }
}
