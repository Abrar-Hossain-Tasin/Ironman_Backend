package com.ironman.repository;

import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.model.WorkRole;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface WorkRoleRepository extends JpaRepository<WorkRole, UUID> {
  /** All roles of one person: the first one, and the others. */
  @Query("select r from WorkRole r where r.standard = ?2 or r.id in (select more.id from User u join u.moreRoles more where u.id = ?1)")
  List<WorkRole> findOf(UUID user, UserRole first);

  Optional<WorkRole> findByStandard(UserRole standard);

  boolean existsByNameIgnoreCaseAndIdNot(String name, UUID id);
}
