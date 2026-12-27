package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.config.Right;
import com.ironman.config.WorkList;
import com.ironman.dto.auth.CreateStaffRequest;
import com.ironman.dto.auth.ResetStaffPasswordRequest;
import com.ironman.dto.auth.UpdateStaffRequest;
import com.ironman.dto.common.ReasonRequest;
import com.ironman.dto.user.AccountHistoryResponse;
import com.ironman.dto.user.UserSummary;
import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.model.WorkRole;
import com.ironman.repository.UserRepository;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The accounts of the staff. Every change works at once and is written down with a reason. */
@Service
@RequiredArgsConstructor
public class StaffService {
  /** The strongest one stands in the account itself, for the history and the lists. */
  private static final List<UserRole> FIRST_ROLE = List.of(UserRole.accounts_admin, UserRole.operations_admin, UserRole.shift_lead, UserRole.delivery_man,
      UserRole.stain_expert, UserRole.ironer, UserRole.packer, UserRole.washer);

  private final UserRepository userRepository;
  private final RightsService rightsService;
  private final RoleService roleService;
  private final PasswordEncoder passwordEncoder;
  private final PrincipalService principalService;
  private final SessionService sessionService;
  private final AuthService authService;
  private final HistoryService historyService;
  private final NotificationService notificationService;
  private final StopService stopService;

  /** Admins are only shown to who may manage them. */
  @Transactional(readOnly = true)
  public List<UserSummary> list(String role) {
    boolean withAdmins = principalService.may(Right.ADMIN_ACCOUNTS);
    return rightsService.staff().stream().filter(worker -> withAdmins || !worker.isOnlyForTheOwner())
        .map(UserSummary::ofStaff).filter(person -> role == null || person.roles().stream().anyMatch(one -> one.key().equals(role))).toList();
  }

  @Transactional
  public UserSummary create(CreateStaffRequest request) {
    var user = new User();
    give(user, request.roles(), request.extraRights() == null ? List.of() : request.extraRights());
    requireOwnPassword(request.ownPassword(), mayManage(user));
    Contact contact = checkedContact(user, !needsNoScreen(user) || request.password() != null, request.phone(), request.email());
    user.setCreatedBy(principalService.currentUser().getId());
    if (request.password() != null) {
      user.setPasswordHash(passwordEncoder.encode(request.password()));
      user.setPasswordFromOffice(true);
    } else if (!needsNoScreen(user)) {
      throw new BadRequestException("Please type a password for the first sign-in.");
    }
    setNameAndContact(user, request.fullName(), contact);
    user = userRepository.save(user);
    boolean noReason = request.reason() == null || request.reason().isBlank();
    historyService.accountChanged(user.getId(), "created", null, namesOf(user), noReason ? "New account" : request.reason());
    noteExtraWork(user, List.of(), noReason ? "New account" : request.reason());
    return shown(user);
  }

  @Transactional
  public UserSummary update(UUID id, UpdateStaffRequest request) {
    User user = staffAccount(id);
    String rolesBefore = namesOf(user);
    List<Right> extraBefore = user.getExtraRights();
    boolean wasOwner = user.getRole() == UserRole.owner;
    boolean wasOnlyForTheOwner = rightsService.now(user).isOnlyForTheOwner();
    boolean didDeliver = delivers(user);

    give(user, request.roles(), request.extraRights() == null ? extraBefore : request.extraRights());
    boolean onlyForTheOwner = mayManage(user);
    requireOwnPassword(request.ownPassword(), wasOnlyForTheOwner || onlyForTheOwner);
    boolean otherWork = !rolesBefore.equals(namesOf(user)) || !extraBefore.equals(user.getExtraRights());
    // An owner may do everything anyway, and only says which work is really the own one
    if (isMyself(user) && otherWork && !(wasOwner && user.getRole() == UserRole.owner)) {
      throw new BadRequestException("Nobody changes the own role. Ask the owner.");
    }
    Contact contact = checkedContact(user, !needsNoScreen(user) || user.getPasswordHash() != null, request.phone(), request.email());
    noteIfChanged(id, "name", user.getFullName(), request.fullName().trim(), request.reason());
    noteIfChanged(id, "phone", user.getPhone(), contact.phone(), request.reason());
    noteIfChanged(id, "email", user.getEmail(), contact.email(), request.reason());
    if (!rolesBefore.equals(namesOf(user))) {
      historyService.accountChanged(id, "role", rolesBefore, namesOf(user), request.reason());
    }
    noteExtraWork(user, extraBefore, request.reason());
    if (didDeliver && !delivers(user)) {
      stopService.takeEverythingFrom(user, request.reason());
    }
    setNameAndContact(user, request.fullName(), contact);
    switchTo(user, request.active(), request.reason());
    return shown(user);
  }

  /** Switching off ends every sign-in at once. The account and its history stay. */
  @Transactional
  public UserSummary setActive(UUID id, boolean active, ReasonRequest request) {
    User user = staffAccount(id);
    if (active) {
      requireOwnPassword(request.ownPassword(), rightsService.now(user).isOnlyForTheOwner());
    }
    switchTo(user, active, request.reason());
    return shown(user);
  }

  /** For somebody who forgot the password. The new one is told by hand. */
  @Transactional
  public void resetPassword(UUID id, ResetStaffPasswordRequest request) {
    User user = staffAccount(id);
    if (user.getPhone() == null && user.getEmail() == null) {
      throw new BadRequestException("Please add a phone number or an e-mail address first. It is needed to sign in.");
    }
    requireOwnPassword(request.ownPassword(), rightsService.now(user).isOnlyForTheOwner());
    user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
    user.setPasswordFromOffice(true);
    sessionService.endAll(id, "password_changed");
    historyService.accountChanged(id, "password", null, null, request.reason());
    notificationService.passwordChanged(user);
  }

  /** Who changed the account, and where the person was signed in. */
  @Transactional(readOnly = true)
  public AccountHistoryResponse history(UUID id) {
    staffAccount(id);
    return new AccountHistoryResponse(sessionService.lastOnes(id), historyService.ofAccount(id));
  }

  private void switchTo(User user, boolean active, String reason) {
    if (user.isActive() == active) {
      return;
    }
    if (isMyself(user)) {
      throw new BadRequestException("Nobody switches off the own account. Ask the owner.");
    }
    user.setActive(active);
    if (!active) {
      sessionService.endAll(user.getId(), "switched_off");
      stopService.takeEverythingFrom(user, reason);
    }
    historyService.accountChanged(user.getId(), "active", !active, active, reason);
  }

  private User staffAccount(UUID id) {
    User user = userRepository.findById(id)
        .filter(found -> found.getRole() != UserRole.customer)
        .orElseThrow(() -> new NotFoundException("Staff account not found"));
    mayManage(user);
    return user;
  }

  /** @return whether only the owner may, because this person has work of the office */
  private boolean mayManage(User user) {
    boolean onlyForTheOwner = rightsService.now(user).isOnlyForTheOwner();
    if (onlyForTheOwner && !principalService.may(Right.ADMIN_ACCOUNTS)) {
      throw new AccessDeniedException("Only the owner may make or change an admin.");
    }
    return onlyForTheOwner;
  }

  /** All roles anew. The first one is kept in the account itself, the others beside it. */
  private void give(User user, List<String> keys, List<Right> extra) {
    if (keys.contains(UserRole.customer.name())) {
      throw new BadRequestException("Customers make their account themselves.");
    }
    boolean isOwner = keys.contains(UserRole.owner.name());
    Set<UUID> before = rightsService.now(user).roles().stream().map(WorkRole::getId).collect(Collectors.toSet());
    List<WorkRole> roles = keys.stream().filter(key -> !key.equals(UserRole.owner.name())).distinct().map(roleService::byKey).toList();
    roles.stream().filter(role -> !role.isActive() && !before.contains(role.getId())).findFirst().ifPresent(role -> {
      throw new BadRequestException("This role is switched off. Please choose another one.");
    });
    Set<Right> work = WorkList.known(extra);
    if (work.size() != Set.copyOf(extra).size()) {
      throw new BadRequestException("This work cannot be given to anybody.");
    }
    if (!work.equals(WorkList.known(user.getExtraRights())) && !principalService.may(Right.ADMIN_ACCOUNTS)) {
      throw new AccessDeniedException("Only the owner gives work beside the roles.");
    }
    if (!isOwner && roles.isEmpty() && work.isEmpty()) {
      throw new BadRequestException("Please choose at least one role.");
    }
    UserRole first = isOwner ? UserRole.owner : FIRST_ROLE.stream().filter(one -> roles.stream().anyMatch(role -> role.getStandard() == one)).findFirst().orElse(UserRole.staff);
    user.setRole(first);
    Set<WorkRole> others = roles.stream().filter(role -> role.getStandard() != first).collect(Collectors.toSet());
    user.getMoreRoles().retainAll(others);
    user.getMoreRoles().addAll(others);
    user.setExtraRights(WorkList.sorted(work));
  }

  private boolean delivers(User user) {
    return user.getRole() == UserRole.owner || rightsService.now(user).does(Right.DELIVER);
  }

  /** Somebody who only washes can do without a sign-in: the shift lead marks the washing. */
  private static boolean needsNoScreen(User user) {
    return user.getRole() == UserRole.washer && user.getMoreRoles().isEmpty() && user.getExtraRights().isEmpty();
  }

  private String namesOf(User user) {
    var names = rightsService.now(user).roles().stream().map(WorkRole::shownName);
    return (user.getRole() == UserRole.owner ? Stream.concat(Stream.of(UserRole.owner.name()), names) : names).collect(Collectors.joining(", "));
  }

  private void noteExtraWork(User user, List<Right> before, String reason) {
    if (!before.equals(user.getExtraRights())) {
      historyService.accountChanged(user.getId(), "extra_work", RoleService.text(before), RoleService.text(user.getExtraRights()), reason);
    }
  }

  private UserSummary shown(User user) {
    return UserSummary.ofStaff(rightsService.now(user));
  }

  /** An owner's phone that lies about is not enough to make one more owner, or to take over an admin's account. */
  private void requireOwnPassword(String typed, boolean needed) {
    if (needed) {
      authService.requirePassword(principalService.currentUser(), typed, "Please type your own password. An admin's account needs it.");
    }
  }

  private record Contact(String phone, String email) {}

  /** Asks the database, so it comes before the first change. */
  private Contact checkedContact(User user, boolean signsIn, String phone, String email) {
    var contact = new Contact(phone == null || phone.isBlank() ? null : PhoneNumbers.required(phone), AuthService.cleanEmail(email));
    if (signsIn && contact.phone() == null && contact.email() == null) {
      throw new BadRequestException("Please type a phone number or an e-mail address. It is needed to sign in.");
    }
    authService.requireFreePhone(contact.phone(), user);
    authService.requireFreeEmail(contact.email(), user);
    return contact;
  }

  /** What an admin types counts as confirmed. */
  private void setNameAndContact(User user, String name, Contact contact) {
    user.setFullName(name.trim());
    user.setPhone(contact.phone());
    user.setPhoneVerified(contact.phone() != null);
    user.setEmail(contact.email());
    user.setEmailVerified(contact.email() != null);
  }

  /** Only that it changed: the history stays for ever and holds no names and numbers. */
  private void noteIfChanged(UUID account, String what, String before, String now, String reason) {
    if (!Objects.equals(before, now)) {
      historyService.accountChanged(account, what, null, null, reason);
    }
  }

  private boolean isMyself(User user) {
    return user.getId().equals(principalService.currentUser().getId());
  }
}
