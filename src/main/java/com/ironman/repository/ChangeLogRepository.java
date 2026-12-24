package com.ironman.repository;

import com.ironman.model.ChangeLogEntry;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChangeLogRepository extends JpaRepository<ChangeLogEntry, Long> {
  List<ChangeLogEntry> findTop50BySubjectAndSubjectIdOrderByIdDesc(String subject, String subjectId);
}
