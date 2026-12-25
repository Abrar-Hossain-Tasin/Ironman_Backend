package com.ironman.repository;

import com.ironman.model.Announcement;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface AnnouncementRepository extends JpaRepository<Announcement, UUID> {
  /** What everybody sees on this day, the newest first. */
  @Query("select a from Announcement a where a.active and a.firstDay <= ?1 and (a.lastDay is null or a.lastDay >= ?1) order by a.createdAt desc")
  List<Announcement> findRunning(LocalDate day);

  /** What runs or comes stands before everything else, so that it can always be switched off, however old it is. */
  @EntityGraph(attributePaths = "changedBy")
  @Query("select a from Announcement a order by case when a.active and (a.lastDay is null or a.lastDay >= ?1) then 0 else 1 end, a.createdAt desc")
  List<Announcement> findForTheOffice(LocalDate today, Pageable first);
}
