package com.ironman.service;

import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Makes the first account of a new database from two settings, and only while there is no owner.
 * All other staff accounts are made by the owner and the operations admin on the website.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FirstOwner implements ApplicationRunner {
  private final UserRepository userRepository;
  private final PasswordEncoder passwordEncoder;

  @Value("${app.first-owner.login}")
  private String login;
  @Value("${app.first-owner.password}")
  private String password;

  @Override
  @Transactional
  public void run(ApplicationArguments arguments) {
    if (login.isBlank() || userRepository.existsByRole(UserRole.owner)) {
      return;
    }
    if (password.length() < 8) {
      throw new IllegalStateException("FIRST_OWNER_PASSWORD needs at least 8 characters.");
    }
    var owner = new User();
    owner.setFullName("Owner");
    owner.setRole(UserRole.owner);
    if (login.indexOf('@') >= 0) {
      owner.setEmail(AuthService.cleanEmail(login));
      owner.setEmailVerified(true);
    } else {
      owner.setPhone(PhoneNumbers.required(login));
      owner.setPhoneVerified(true);
    }
    owner.setPasswordHash(passwordEncoder.encode(password));
    owner.setPasswordFromOffice(true); // it stands in the settings of the server
    userRepository.save(owner);
    log.info("The first owner account is made. Take FIRST_OWNER_PASSWORD out of the settings and choose a new password.");
  }
}
