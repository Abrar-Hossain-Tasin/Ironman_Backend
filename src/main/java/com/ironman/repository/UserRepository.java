package com.ironman.repository;

import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.service.PhoneNumbers;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.NativeQuery;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, UUID> {
  Optional<User> findByPhone(String phone);
  Optional<User> findByEmail(String email);
  List<User> findByRole(UserRole role);
  /** Everybody who works here, with their other roles, by name. */
  @Query("select distinct u from User u left join fetch u.moreRoles where u.role <> com.ironman.model.UserRole.customer order by u.fullName")
  List<User> findStaff();
  boolean existsByRole(UserRole role);

  /** Removes everything personal. The database knows all places, see V12. */
  @NativeQuery("select 1 from (select forget_customer(:customer)) done")
  Integer forget(@Param("customer") UUID customer);

  /** By phone number, in any spelling, or by e-mail address. */
  default Optional<User> findByLogin(String login) {
    if (login.indexOf('@') >= 0) {
      return findByEmail(login.trim().toLowerCase(Locale.ROOT));
    }
    String phone = PhoneNumbers.clean(login);
    return phone == null ? Optional.empty() : findByPhone(phone);
  }

  /**
   * Customer-list page with a free-text filter over name / email / phone.
   * Sorted by user.createdAt desc — newest signups first. We hand the role
   * filter in JPQL rather than rely on enum binding quirks.
   */
  @Query(
      "select u from User u "
          + "where u.role = :role "
          + "  and (:q is null or :q = '' "
          + "       or lower(u.fullName) like lower(concat('%', :q, '%')) "
          + "       or lower(u.email) like lower(concat('%', :q, '%')) "
          + "       or lower(u.phone) like lower(concat('%', :q, '%'))) "
          + "order by u.createdAt desc")
  Page<User> searchByRole(@Param("role") UserRole role, @Param("q") String query, Pageable pageable);

  /** A whole phone number is found in any spelling. */
  default Page<User> searchCustomers(String query, Pageable pageable) {
    String phone = PhoneNumbers.clean(query);
    return searchByRole(UserRole.customer, phone == null ? query : phone, pageable);
  }
}
