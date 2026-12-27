package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.dto.user.AddressRequest;
import com.ironman.dto.user.AddressResponse;
import com.ironman.dto.user.ChangePasswordRequest;
import com.ironman.dto.user.SessionResponse;
import com.ironman.dto.user.UpdateProfileRequest;
import com.ironman.dto.user.UserSummary;
import com.ironman.model.Address;
import com.ironman.model.AuthCodePurpose;
import com.ironman.model.ContactWay;
import com.ironman.model.User;
import com.ironman.repository.AddressRepository;
import com.ironman.repository.UserRepository;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
public class UserService {
  private final PrincipalService principalService;
  private final UserRepository userRepository;
  private final AddressRepository addressRepository;
  private final PasswordEncoder passwordEncoder;
  private final NotificationService notificationService;
  private final AuthService authService;
  private final AuthCodeService authCodeService;
  private final SessionService sessionService;
  private final RightsService rightsService;
  private final SettingsService settingsService;
  private final TransactionTemplate transaction;

  public UserSummary me() {
    return shown(principalService.currentUser());
  }

  private UserSummary shown(User me) {
    return UserSummary.ofMyself(rightsService.worker(me), principalService.rights());
  }

  /**
   * Name, picture and language change at once. The phone number and the e-mail address sign in, so
   * they need the password, and a new number also needs its code.
   */
  public UserSummary updateMe(UpdateProfileRequest request) {
    User me = principalService.currentUser();
    String phone = request.phone() == null || request.phone().isBlank() ? null : PhoneNumbers.required(request.phone());
    String email = AuthService.cleanEmail(request.email());
    boolean newPhone = !Objects.equals(phone, me.getPhone());
    boolean newEmail = !Objects.equals(email, me.getEmail());
    if (newPhone && phone == null) {
      throw new BadRequestException("The phone number cannot be empty.");
    }
    if (newPhone || newEmail) {
      authService.requirePassword(me, request.currentPassword(),
          "Please type your password to change your phone number or e-mail address.");
    }
    User changed = newPhone
        ? authCodeService.ifRight(phone, AuthCodePurpose.phone_verification,
            Objects.requireNonNullElse(request.phoneCode(), ""), () -> save(me.getId(), request, phone, email))
        : transaction.execute(status -> save(me.getId(), request, phone, email));
    return shown(changed);
  }

  private User save(UUID id, UpdateProfileRequest request, String phone, String email) {
    User user = userRepository.findById(id).orElseThrow();
    if (!Objects.equals(phone, user.getPhone())) {
      authService.requireFreePhone(phone, user);
      user.setPhone(phone);
      user.setPhoneVerified(true);
    }
    if (!Objects.equals(email, user.getEmail())) {
      authService.requireFreeEmail(email, user);
      user.setEmail(email);
      user.setEmailVerified(false);
    }
    user.setFullName(request.fullName().trim());
    user.setProfilePictureUrl(request.profilePictureUrl());
    if (request.language() != null) {
      user.setLanguage(request.language());
    }
    return user;
  }

  @Transactional
  public void chooseLanguage(String language) {
    UUID me = principalService.currentUser().getId();
    userRepository.findById(me).orElseThrow().setLanguage(language);
  }

  @Transactional(readOnly = true)
  public List<AddressResponse> myAddresses() {
    return addressRepository.findByUserIdOrderByDefaultAddressDescCreatedAtDesc(principalService.currentUser().getId())
        .stream()
        .map(AddressResponse::from)
        .toList();
  }

  @Transactional
  public AddressResponse addAddress(AddressRequest request) {
    return addAddress(principalService.currentUser(), request);
  }

  AddressResponse addAddress(User user, AddressRequest request) {
    var address = new Address();
    address.setUser(user);
    return save(address, request);
  }

  @Transactional
  public AddressResponse updateAddress(UUID id, AddressRequest request) {
    User user = principalService.currentUser();
    Address address = addressRepository.findByIdAndUserId(id, user.getId())
        .orElseThrow(() -> new NotFoundException("Address not found"));
    return save(address, request);
  }

  @Transactional
  public void deleteAddress(UUID id) {
    User user = principalService.currentUser();
    Address address = addressRepository.findByIdAndUserId(id, user.getId())
        .orElseThrow(() -> new NotFoundException("Address not found"));
    addressRepository.delete(address);
  }

  /**
   * Logged-in password change. Requires the current password to be supplied to
   * prevent session-hijack pivots, ends the sign-ins on all other phones and browsers,
   * and emails the user once the change lands so they have an audit trail if it wasn't them.
   */
  @Transactional
  public void changePassword(ChangePasswordRequest request) {
    User user = userRepository.findById(principalService.currentUser().getId()).orElseThrow();
    authService.requirePassword(user, request.currentPassword(), "Current password is incorrect");
    if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
      throw new BadRequestException("New password must be different from current password");
    }
    user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
    user.setPasswordFromOffice(false);
    sessionService.endOthers(user.getId(), principalService.currentSessionId(), "password_changed");
    notificationService.passwordChanged(user);
  }

  /**
   * Name, phone number and address leave everywhere, orders and payments stay without them. The database refuses it
   * while an order is open or money is due.
   */
  @Transactional
  public void deleteMyAccount(String password) {
    User me = principalService.currentUser();
    authService.requirePassword(me, password, "This password is wrong.");
    userRepository.forget(me.getId());
  }

  /** The phones and browsers on which this account is signed in. */
  public List<SessionResponse> mySessions() {
    UUID current = principalService.currentSessionId();
    return sessionService.open(principalService.currentUser().getId()).stream()
        .map(session -> SessionResponse.from(session, current))
        .toList();
  }

  public void savePushToken(String token) {
    sessionService.savePushToken(principalService.currentSessionId(), token);
  }

  /** Signs out everywhere else. */
  public int endOtherSessions() {
    return sessionService.endOthers(principalService.currentUser().getId(), principalService.currentSessionId(), "signed_out");
  }

  private AddressResponse save(Address address, AddressRequest request) {
    if (request.defaultAddress()) {
      // The database allows one for each person, so the old one goes first
      addressRepository.findByUserIdAndDefaultAddressTrue(address.getUser().getId())
          .filter(other -> !other.getId().equals(address.getId()))
          .ifPresent(other -> {
            other.setDefaultAddress(false);
            addressRepository.saveAndFlush(other);
          });
    }
    address.setLabel(request.label());
    address.setAddressLine1(request.addressLine1());
    address.setAddressLine2(request.addressLine2());
    address.setArea(settingsService.servedArea(request.areaId()));
    address.setCity(request.city());
    address.setPostalCode(request.postalCode());
    address.setLatitude(request.latitude());
    address.setLongitude(request.longitude());
    address.setContactWay(request.contactWay() == null ? ContactWay.message : request.contactWay());
    address.setPeople(request.people() == null ? List.of() : request.people().stream().map(String::trim).toList());
    address.setDefaultAddress(request.defaultAddress());
    return AddressResponse.from(addressRepository.save(address));
  }
}
