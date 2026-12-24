package com.ironman.repository;

import com.ironman.model.ChangeLogEntry;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChangeLogRepository extends JpaRepository<ChangeLogEntry, Long> {
  List<ChangeLogEntry> findTop30BySubjectInOrderByIdDesc(Collection<String> subjects);

  List<ChangeLogEntry> findTop50BySubjectAndSubjectIdOrderByIdDesc(String subject, String subjectId);

  Optional<ChangeLogEntry> findFirstBySubjectAndSubjectIdAndWhatAndOldValueOrderByIdDesc(String subject, String subjectId, String what, String oldValue);
}
