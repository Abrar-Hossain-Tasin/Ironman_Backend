package com.ironman.repository;

import com.ironman.model.Area;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface AreaRepository extends JpaRepository<Area, UUID> {
  @EntityGraph(attributePaths = "usualDeliveryMan")
  List<Area> findAllByOrderByDisplayOrderAscNameAsc();

  @Query("select count(a) > 0 from Area a where a.id <> ?3 and (lower(a.name) = lower(?1) or a.nameBn = ?2)")
  boolean existsWithName(String name, String nameBn, UUID except);

  List<Area> findByActiveTrueOrderByDisplayOrderAscNameAsc();
}
