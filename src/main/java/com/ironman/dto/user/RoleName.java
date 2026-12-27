package com.ironman.dto.user;

import com.ironman.model.UserRole;
import com.ironman.model.WorkRole;
import com.ironman.service.RightsService;
import java.util.ArrayList;
import java.util.List;

/**
 * @param key  "ironer", or the id of a role that the owner made
 * @param name only of a role that the owner made. The pages know the others in both languages
 */
public record RoleName(String key, String name) {
  public static RoleName from(WorkRole role) {
    return new RoleName(role.key(), role.getName());
  }

  public static List<RoleName> of(RightsService.Worker worker) {
    var names = new ArrayList<RoleName>();
    if (worker.user().getRole() == UserRole.owner) {
      names.add(new RoleName(UserRole.owner.name(), null));
    }
    worker.roles().forEach(role -> names.add(from(role)));
    return names;
  }
}
