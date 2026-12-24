package com.ironman.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

/** With a mock, because the database of the other tests always has an owner. */
class FirstOwnerTest {
  private final UserRepository users = mock(UserRepository.class);

  @Test
  void aNewDatabaseGetsItsOwner() {
    start("01712 345678", "Test-only-pass-1");
    var saved = ArgumentCaptor.forClass(User.class);
    verify(users).save(saved.capture());
    assertThat(saved.getValue().getRole()).isEqualTo(UserRole.owner);
    assertThat(saved.getValue().getPhone()).isEqualTo("+8801712345678");
    assertThat(new BCryptPasswordEncoder().matches("Test-only-pass-1", saved.getValue().getPasswordHash())).isTrue();
  }

  @Test
  void theSettingsDoNothingLater() {
    when(users.existsByRole(UserRole.owner)).thenReturn(true);
    start("01712345678", "Test-only-pass-1");
    start("", "");
    verify(users, never()).save(any());
  }

  @Test
  void aWeakPasswordIsRefused() {
    assertThatThrownBy(() -> start("owner@test.local", "short")).hasMessageContaining("8 characters");
    verify(users, never()).save(any());
  }

  private void start(String login, String password) {
    var firstOwner = new FirstOwner(users, new BCryptPasswordEncoder());
    ReflectionTestUtils.setField(firstOwner, "login", login);
    ReflectionTestUtils.setField(firstOwner, "password", password);
    firstOwner.run(null);
  }
}
