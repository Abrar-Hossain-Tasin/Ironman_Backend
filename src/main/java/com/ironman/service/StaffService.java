package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.config.Right;
import com.ironman.dto.auth.CreateStaffRequest;
import com.ironman.dto.auth.ResetStaffPasswordRequest;
import com.ironman.dto.auth.UpdateStaffRequest;
import com.ironman.dto.common.ReasonRequest;
import com.ironman.dto.user.AccountHistoryResponse;
import com.ironman.dto.user.UserSummary;
import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.repository.UserRepository;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The accounts of the staff. Every change works at once and is written down with a reason. */
@Service
@RequiredArgsConstructor
public class StaffService {
  private final UserRepository userRepository;
  private final PasswordEncoder passwordEncoder;
  private final PrincipalService principalService;
  private final SessionService sessionService;
  private final AuthService authService;
  private final HistoryService historyService;
  private final NotificationService notificationService;
  private final StopService stopService;

  /** Admins are only shown to who may manage them. */
  @Transactional(readOnly = true)
  public List<UserSummary> list(UserRole role) {
    boolean withAdmins = Right.ADMIN_ACCOUNTS.allows(principalService.currentUser().getRole());
    var roles = Arrays.stream(UserRole.values())
        .filter(any -> any != UserRole.customer && (withAdmins || !any.isAdmin()))
        .filter(any -> role == null || any == role)
        .toList();
    return userRepository.findByRoleInOrderByFullName(roles).stream().map(UserSummary::from).toList();
  }

  @Transactional
  public UserSummary create(CreateStaffRequest request) {
    requireMayManage(request.role());
    requireOwnPassword(request.ownPassword(), request.role());
    var user = new User();
    Contact contact = checkedContact(user, request.role() != UserRole.washer || request.password() != null, request.phone(), request.email());
    user.setCreatedBy(principalService.currentUser().getId());
    user.setRole(request.role());
    if (request.password() != null) {
      user.setPasswordHash(passwordEncoder.encode(request.password()));
      user.setPasswordFromOffice(true);
    } else if (request.role() != UserRole.washer) {
      throw new BadRequestException("Please type a password for the first sign-in.");
    }
    setNameAndContact(user, request.fullName(), contact);
    user = userRepository.save(user);
    boolean noReason = request.reason() == null || request.reason().isBlank();
    historyService.accountChanged(user.getId(), "created", null, user.getRole(), noReason ? "New account" : request.reason());
    return UserSummary.from(user);
  }

  @Transactional
  public UserSummary update(UUID id, UpdateStaffRequest request) {
    User user = staffAccount(id);
    requireMayManage(request.role());
    requireOwnPassword(request.ownPassword(), user.getRole(), request.role());
    if (isMyself(user) && request.role() != user.getRole()) {
      throw new BadRequestException("Nobody changes the own role. Ask the owner.");
    }
    Contact contact = checkedContact(user, request.role() != UserRole.washer || user.getPasswordHash() != null, request.phone(), request.email());
    noteIfChanged(id, "name", user.getFullName(), request.fullName().trim(), request.reason());
    noteIfChanged(id, "phone", user.getPhone(), contact.phone(), request.reason());
    noteIfChanged(id, "email", user.getEmail(), contact.email(), request.reason());
    if (user.getRole() != request.role()) {
      historyService.accountChanged(id, "role", user.getRole(), request.role(), request.reason());
      if (user.getRole() == UserRole.delivery_man) {
        stopService.takeEverythingFrom(user, request.reason());
      }
    }
    user.setRole(request.role());
    setNameAndContact(user, request.fullName(), contact);
    switchTo(user, request.active(), request.reason());
    return UserSummary.from(user);
  }

  /** Switching off ends every sign-in at once. The account and its history stay. */
  @Transactional
  public UserSummary setActive(UUID id, boolean active, ReasonRequest request) {
    User user = staffAccount(id);
    if (active) {
      requireOwnPassword(request.ownPassword(), user.getRole());
    }
    switchTo(user, active, request.reason());
    return UserSummary.from(user);
  }

  /** For somebody who forgot the password. The new one is told by hand. */
  @Transactional
  public void resetPassword(UUID id, ResetStaffPasswordRequest request) {
    User user = staffAccount(id);
    if (user.getPhone() == null && user.getEmail() == null) {
      throw new BadRequestException("Please add a phone number or an e-mail address first. It is needed to sign in.");
    }
    requireOwnPassword(request.ownPassword(), user.getRole());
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
    requireMayManage(user.getRole());
    return user;
  }

  private void requireMayManage(UserRole role) {
    if (role == UserRole.customer) {
      throw new BadRequestException("Customers make their account themselves.");
    }
    if (role.isAdmin() && !Right.ADMIN_ACCOUNTS.allows(principalService.currentUser().getRole())) {
      throw new AccessDeniedException("Only the owner may make or change an admin.");
    }
  }

  /** An owner's phone that lies about is not enough to make one more owner, or to take over an admin's account. */
  private void requireOwnPassword(String typed, UserRole... roles) {
    if (Arrays.stream(roles).anyMatch(UserRole::isAdmin)) {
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
