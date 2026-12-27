package com.ironman.dto.auth;

import com.ironman.config.Right;
import com.ironman.config.WorkList;
import java.util.List;
import java.util.UUID;

/** @param work everything that can be ticked, in the order of the page */
public record RolesResponse(List<Work> work, List<Role> roles) {

  /**
   * @param onlyByOwner work of the office: only the owner gives it to somebody
   * @param brings      other work from the list that comes along
   */
  public record Work(Right right, WorkList.Area area, boolean onlyByOwner, List<Right> brings) {
    public static Work from(WorkList.Work work) {
      return new Work(work.right(), work.area(), work.isOnlyFromTheOwner(), WorkList.sorted(work.brings()));
    }
  }

  /**
   * @param key         "ironer", or the id. A person is given a role by it
   * @param name        only of a role that the owner made. The pages know the others in both languages
   * @param standard    what the system brings, to go back to it. Null for a role that the owner made
   * @param onlyByOwner has work of the office, so only the owner gives this role
   * @param people      who has it now. Admins only for the owner
   */
  public record Role(UUID id, String key, String name, List<Right> work, List<Right> standard, boolean onlyByOwner, boolean active, List<String> people) {}
}
