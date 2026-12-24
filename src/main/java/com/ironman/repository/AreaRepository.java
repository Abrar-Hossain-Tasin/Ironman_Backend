package com.ironman.repository;

import com.ironman.model.Area;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AreaRepository extends JpaRepository<Area, UUID> {
  List<Area> findByActiveTrueOrderByDisplayOrderAscNameAsc();
}
