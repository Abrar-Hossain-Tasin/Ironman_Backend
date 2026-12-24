package com.ironman.repository;

import com.ironman.model.Coupon;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface CouponRepository extends JpaRepository<Coupon, UUID> {
  Optional<Coupon> findByCodeIgnoreCase(String code);

  /** For a booking: whoever wants the same coupon now waits until this one is saved. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select c from Coupon c where lower(c.code) = lower(?1)")
  Optional<Coupon> findForUpdate(String code);

  List<Coupon> findAllByOrderByCreatedAtDesc();
}
