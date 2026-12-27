package com.ironman.dto.auth;

import com.ironman.config.Right;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * @param name        only for a role that the owner makes. Empty in a change: as it is
 * @param work        everything that is ticked. Empty: as the system brings it, only for a role that comes with the system
 * @param reason      not needed for a new role
 * @param ownPassword needed if the role gets work of the office that it did not have
 */
public record RoleRequest(@Size(max = 40) String name, List<@NotNull Right> work, boolean active, @Size(max = 500) String reason, String ownPassword) {}
