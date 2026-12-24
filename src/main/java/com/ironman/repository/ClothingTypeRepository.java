package com.ironman.repository;

import com.ironman.model.ClothingType;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ClothingTypeRepository extends JpaRepository<ClothingType, UUID> {
  List<ClothingType> findAllByOrderByDisplayOrderAscNameAsc();

  @Query("select count(t) > 0 from ClothingType t where t.id <> ?3 and (lower(t.name) = lower(?1) or t.nameBn = ?2)")
  boolean existsWithName(String name, String nameBn, UUID except);

  List<ClothingType> findByActiveTrueOrderByDisplayOrderAscNameAsc();
}
