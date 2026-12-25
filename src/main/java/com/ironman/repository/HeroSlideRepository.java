package com.ironman.repository;

import com.ironman.model.HeroSlide;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface HeroSlideRepository extends JpaRepository<HeroSlide, UUID> {
  List<HeroSlide> findByActiveTrueOrderByDisplayOrderAscCreatedAtAsc();

  @EntityGraph(attributePaths = "changedBy")
  List<HeroSlide> findAllByOrderByDisplayOrderAscCreatedAtAsc();

  long countByActiveTrueAndIdNot(UUID except);
}
