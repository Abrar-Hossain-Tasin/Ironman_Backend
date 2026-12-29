package com.ironman.repository;

import com.ironman.model.ChangeLogEntry;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChangeLogRepository extends JpaRepository<ChangeLogEntry, Long> {
  List<ChangeLogEntry> findTop30BySubjectInOrderByIdDesc(Collection<String> subjects);

  List<ChangeLogEntry> findTop50BySubjectAndSubjectIdOrderByIdDesc(String subject, String subjectId);

  /** What this person has changed since then, the last one first. */
  List<ChangeLogEntry> findBySubjectAndWhatAndChangedByAndChangedAtAfterOrderByIdDesc(String subject, String what, UUID person, Instant since);

  Optional<ChangeLogEntry> findFirstBySubjectAndSubjectIdAndWhatOrderByIdDesc(String subject, String subjectId, String what);

  Optional<ChangeLogEntry> findFirstBySubjectAndSubjectIdAndWhatAndOldValueOrderByIdDesc(String subject, String subjectId, String what, String oldValue);
}
