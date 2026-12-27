package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.config.Right;
import com.ironman.config.WorkList;
import com.ironman.dto.auth.RoleRequest;
import com.ironman.dto.auth.RolesResponse;
import com.ironman.dto.user.RoleName;
import com.ironman.model.UserRole;
import com.ironman.model.WorkRole;
import com.ironman.repository.WorkRoleRepository;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The roles, and what is ticked for each of them. Only the owner changes them, and every change works at once for everybody who has the role. */
@Service
@RequiredArgsConstructor
public class RoleService {
  private static final UUID NONE = new UUID(0, 0);

  private final WorkRoleRepository workRoleRepository;
  private final RightsService rightsService;
  private final PrincipalService principalService;
  private final AuthService authService;
  private final HistoryService historyService;
  private final StopService stopService;

  @Transactional(readOnly = true)
  public RolesResponse roles() {
    var staff = rightsService.staff().stream().filter(worker -> worker.user().isActive())
        .filter(worker -> principalService.may(Right.ADMIN_ACCOUNTS) || !worker.isOnlyForTheOwner()).toList();
    return new RolesResponse(WorkList.all().stream().map(RolesResponse.Work::from).toList(), all().stream().map(role ->
        new RolesResponse.Role(role.getId(), role.key(), role.getName(), WorkList.sorted(role.work()),
            role.getStandard() == null ? null : WorkList.sorted(WorkList.standardOf(role.getStandard())), WorkList.isOnlyFromTheOwner(role.work()), role.isActive(),
            staff.stream().filter(worker -> has(worker, role)).map(worker -> worker.user().getFullName()).toList())).toList());
  }

  /** For somebody who writes to all people with one role. */
  @Transactional(readOnly = true)
  public List<RoleName> names() {
    return all().stream().filter(WorkRole::isActive).map(RoleName::from).toList();
  }

  /** @param id empty for a new role */
  @Transactional
  public RolesResponse save(UUID id, RoleRequest request) {
    WorkRole role = id == null ? new WorkRole() : workRoleRepository.findById(id).orElseThrow(() -> new NotFoundException("Role not found"));
    boolean isOwn = role.getStandard() == null;
    String reason = request.reason() == null || request.reason().isBlank() ? null : request.reason().trim();
    if (id != null && reason == null) {
      throw new BadRequestException("Please write a reason.");
    }
    Set<Right> before = id == null ? Set.of() : role.work();
    String nameBefore = role.getName();
    boolean activeBefore = role.isActive();
    List<RightsService.Worker> have = id == null ? List.of() : rightsService.staff().stream().filter(worker -> has(worker, role)).toList();

    Set<Right> now = wanted(request, role);
    if (WorkList.known(now).stream().anyMatch(right -> !before.contains(right) && WorkList.isOnlyFromTheOwner(Set.of(right)))) {
      authService.requirePassword(principalService.currentUser(), request.ownPassword(), "Please type your own password. Work of the office needs it.");
    }
    if (!request.active() && have.stream().anyMatch(worker -> worker.user().isActive())) {
      throw new BadRequestException("Somebody still has this role. Please give these people another one first.");
    }
    if (isOwn && (id == null || request.name() != null)) {
      role.setName(freeName(request.name(), id));
    }
    role.setRights(!isOwn && now.equals(WorkList.standardOf(role.getStandard())) ? null : WorkList.sorted(now));
    role.setActive(request.active());
    if (id == null) {
      role.setCreatedBy(principalService.currentUser().getId());
    }
    UUID saved = workRoleRepository.saveAndFlush(role).getId();

    if (id == null) {
      historyService.changed("role", saved, "created", null, text(now), reason == null ? "New role" : reason);
      return roles();
    }
    historyService.changedIfOther("role", saved, "name", nameBefore, role.getName(), reason);
    historyService.changedIfOther("role", saved, "work", text(before), text(now), reason);
    historyService.changedIfOther("role", saved, "active", activeBefore, role.isActive(), reason);
    // Their visits go back to planning, as if they had got another role
    have.stream().filter(worker -> worker.does(Right.DELIVER)).map(RightsService.Worker::user)
        .filter(user -> user.getRole() != UserRole.owner && !rightsService.of(user).contains(Right.DELIVER)).forEach(user -> stopService.takeEverythingFrom(user, reason));
    return roles();
  }

  /** @param key "ironer", or the id of a role that the owner made */
  WorkRole byKey(String key) {
    return workRoleRepository.findAll().stream().filter(role -> role.key().equals(key)).findFirst().orElseThrow(() -> new BadRequestException("This role does not exist."));
  }

  /** For the history: the names of the rights, which the pages show in words. */
  static String text(Collection<Right> work) {
    return work.isEmpty() ? null : WorkList.sorted(work).stream().map(Right::name).collect(Collectors.joining(", "));
  }

  private static Set<Right> wanted(RoleRequest request, WorkRole role) {
    if (request.work() == null && role.getStandard() != null) {
      return WorkList.standardOf(role.getStandard());
    }
    if (request.work() == null || request.work().isEmpty()) {
      throw new BadRequestException("Please tick at least one kind of work.");
    }
    Set<Right> now = WorkList.known(request.work());
    if (now.size() != Set.copyOf(request.work()).size()) {
      throw new BadRequestException("This work cannot be given to anybody.");
    }
    return now;
  }

  private String freeName(String typed, UUID id) {
    if (typed == null || typed.isBlank()) {
      throw new BadRequestException("Please write a name for the role.");
    }
    String name = typed.trim();
    boolean isStandard = UserRole.STAFF.stream().anyMatch(role -> role.name().replace('_', ' ').equalsIgnoreCase(name));
    if (isStandard || workRoleRepository.existsByNameIgnoreCaseAndIdNot(name, id == null ? NONE : id)) {
      throw new BadRequestException("There is a role with this name already.");
    }
    return name;
  }

  private List<WorkRole> all() {
    return workRoleRepository.findAll().stream().sorted(Comparator.comparing(WorkRole::getStandard, Comparator.nullsLast(Comparator.naturalOrder()))
        .thenComparing(WorkRole::shownName, String.CASE_INSENSITIVE_ORDER)).toList();
  }

  private static boolean has(RightsService.Worker worker, WorkRole role) {
    return worker.roles().stream().anyMatch(one -> one.getId().equals(role.getId()));
  }
}
