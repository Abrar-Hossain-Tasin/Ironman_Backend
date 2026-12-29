package com.ironman.repository;

import com.ironman.model.WayPoint;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface WayPointRepository extends JpaRepository<WayPoint, Long> {
  @Query("select p from WayPoint p where p.deliveryMan.id = ?1 and p.foundAt >= ?2 and p.foundAt < ?3 order by p.foundAt, p.id")
  List<WayPoint> findWay(UUID deliveryMan, Instant from, Instant until);

  Optional<WayPoint> findFirstByDeliveryManIdOrderByFoundAtDesc(UUID deliveryMan);

  @Query("select distinct p.deliveryMan.id from WayPoint p where p.foundAt >= ?1 and p.foundAt < ?2")
  List<UUID> findWhoWasFollowed(Instant from, Instant until);

  @Modifying
  @Query("delete from WayPoint p where p.foundAt < ?1")
  int deleteOld(Instant before);
}
