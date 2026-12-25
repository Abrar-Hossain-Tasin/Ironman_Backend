package com.ironman.repository;

import com.ironman.model.PartKind;
import com.ironman.model.ServicePricing;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/** A price that has not ended is the price of today. */
public interface ServicePricingRepository extends JpaRepository<ServicePricing, UUID> {
  @EntityGraph(attributePaths = {"serviceCategory", "clothingType"})
  @Query("""
      select p from ServicePricing p where p.effectiveTo is null and p.serviceCategory.active and p.clothingType.active
      order by p.clothingType.displayOrder, p.serviceCategory.displayOrder""")
  List<ServicePricing> findToday();

  @EntityGraph(attributePaths = {"serviceCategory", "clothingType", "setByAdmin"})
  @Query("select p from ServicePricing p order by p.effectiveFrom desc, p.clothingType.displayOrder, p.serviceCategory.displayOrder")
  List<ServicePricing> findHistory();

  @Query("""
      select p from ServicePricing p where p.effectiveTo is null
      and p.serviceCategory.id = ?1 and p.serviceCategory.active and p.clothingType.id = ?2 and p.clothingType.active""")
  Optional<ServicePricing> findToday(UUID categoryId, UUID clothingTypeId);

  /** What it cost at that moment to clean this piece and not iron it. */
  @Query("""
      select min(p.price) from ServicePricing p where p.clothingType.id = ?1 and p.serviceCategory.part = ?2 and p.serviceCategory.needsCleaning
      and not p.serviceCategory.needsIroning and p.effectiveFrom <= ?3 and (p.effectiveTo is null or p.effectiveTo > ?3)""")
  Optional<BigDecimal> findForCleaningOnly(UUID clothingTypeId, PartKind part, Instant moment);
}
