package com.ironman.dto.user;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ironman.config.Right;
import com.ironman.model.User;
import com.ironman.model.UserRole;
import java.util.List;
import java.util.UUID;

/** @param rights what this person may do. Only in the answer to the person, for the menu and the pages */
public record UserSummary(
    UUID id,
    String fullName,
    String email,
    String phone,
    UserRole role,
    String profilePictureUrl,
    boolean active,
    boolean emailVerified,
    boolean phoneVerified,
    String language,
    boolean passwordFromOffice,
    @JsonInclude(JsonInclude.Include.NON_NULL) List<Right> rights
) {
  public static UserSummary from(User user) {
    return from(user, null);
  }

  public static UserSummary ofMyself(User user) {
    return from(user, Right.of(user.getRole()));
  }

  private static UserSummary from(User user, List<Right> rights) {
    return new UserSummary(
        user.getId(),
        user.getFullName(),
        user.getEmail(),
        user.getPhone(),
        user.getRole(),
        user.getProfilePictureUrl(),
        user.isActive(),
        user.isEmailVerified(),
        user.isPhoneVerified(),
        user.getLanguage(),
        user.isPasswordFromOffice(),
        rights
    );
  }
}
