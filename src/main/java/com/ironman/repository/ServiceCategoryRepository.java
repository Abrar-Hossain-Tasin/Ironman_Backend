package com.ironman.repository;

import com.ironman.model.ServiceCategory;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ServiceCategoryRepository extends JpaRepository<ServiceCategory, UUID> {
  List<ServiceCategory> findByActiveTrueOrderByDisplayOrderAscNameAsc();

  List<ServiceCategory> findAllByOrderByDisplayOrderAscNameAsc();

  boolean existsByCode(String code);

  @Query("select count(s) > 0 from ServiceCategory s where (lower(s.name) = lower(?1) or s.nameBn = ?2) and s.id <> ?3")
  boolean existsWithName(String name, String nameBn, UUID besides);
}
