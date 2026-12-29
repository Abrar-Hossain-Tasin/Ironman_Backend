package com.ironman.repository;

import com.ironman.model.WayGap;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface WayGapRepository extends JpaRepository<WayGap, UUID> {
  Optional<WayGap> findByDeliveryManIdAndEndedAtIsNull(UUID deliveryMan);

  boolean existsByDeliveryManIdAndToldAtAfter(UUID deliveryMan, Instant moment);

  @Query("select g from WayGap g where g.deliveryMan.id = ?1 and g.beganAt < ?3 and (g.endedAt is null or g.endedAt > ?2) order by g.beganAt")
  List<WayGap> findOfDay(UUID deliveryMan, Instant from, Instant until);

  /** Yesterday's: nothing comes any more after the working hours. */
  @Modifying
  @Query("update WayGap g set g.endedAt = ?1 where g.endedAt is null and g.beganAt < ?1")
  int endAll(Instant moment);

  @Modifying
  @Query("delete from WayGap g where g.beganAt < ?1")
  int deleteOld(Instant before);
}
