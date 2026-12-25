package com.ironman.repository;

import com.ironman.model.Photo;
import com.ironman.model.PhotoPurpose;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PhotoRepository extends JpaRepository<Photo, UUID> {
  boolean existsByOrderIdAndPurpose(UUID order, PhotoPurpose purpose);

  long countByPieceId(UUID piece);

  long countByIssueId(UUID issue);

  List<Photo> findByIssueIdOrderByTakenAt(UUID issue);
}
