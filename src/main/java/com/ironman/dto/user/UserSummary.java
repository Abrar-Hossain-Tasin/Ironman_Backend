package com.ironman.dto.user;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ironman.config.Right;
import com.ironman.config.WorkList;
import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.service.RightsService;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * @param role        the first role. To show all of them, take roles
 * @param rights      what this person may do. Only in the answer to the person, for the menu and the pages
 * @param roles       only of somebody who works here, for the person and the page of the staff
 * @param extraRights work only for this person, beside the roles. Only for the page of the staff
 * @param work        what the roles and the extra work say together. An owner may do more than that. For the same two
 * @param onlyByOwner only the owner changes this account, with the own password. Only for the page of the staff
 */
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
    @JsonInclude(JsonInclude.Include.NON_NULL) Collection<Right> rights,
    @JsonInclude(JsonInclude.Include.NON_NULL) List<RoleName> roles,
    @JsonInclude(JsonInclude.Include.NON_NULL) List<Right> extraRights,
    @JsonInclude(JsonInclude.Include.NON_NULL) List<Right> work,
    @JsonInclude(JsonInclude.Include.NON_NULL) Boolean onlyByOwner
) {
  public static UserSummary from(User user) {
    return from(user, null, null, null, null, null);
  }

  public static UserSummary ofMyself(RightsService.Worker me, Set<Right> rights) {
    boolean worksHere = me.user().getRole() != UserRole.customer;
    return from(me.user(), rights, worksHere ? RoleName.of(me) : null, null, worksHere ? WorkList.sorted(me.work()) : null, null);
  }

  public static UserSummary ofStaff(RightsService.Worker worker) {
    return from(worker.user(), null, RoleName.of(worker), worker.user().getExtraRights(), WorkList.sorted(worker.work()), worker.isOnlyForTheOwner());
  }

  private static UserSummary from(User user, Collection<Right> rights, List<RoleName> roles, List<Right> extraRights, List<Right> work, Boolean onlyByOwner) {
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
        rights,
        roles,
        extraRights,
        work,
        onlyByOwner
    );
  }
}
