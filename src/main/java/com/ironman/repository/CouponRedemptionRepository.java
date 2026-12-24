package com.ironman.repository;

import com.ironman.model.CouponRedemption;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface CouponRedemptionRepository extends JpaRepository<CouponRedemption, UUID> {
  /** A cancelled order gives the coupon back. */
  @Query("""
      select count(r) from CouponRedemption r where r.coupon.id = ?1 and r.customer.id = ?2
      and r.order.status <> com.ironman.model.OrderStatus.cancelled""")
  long countUses(UUID coupon, UUID customer);

  Optional<CouponRedemption> findByOrderId(UUID order);
}
