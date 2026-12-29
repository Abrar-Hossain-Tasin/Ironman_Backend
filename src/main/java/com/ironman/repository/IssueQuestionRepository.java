package com.ironman.repository;

import com.ironman.model.IssueQuestion;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IssueQuestionRepository extends JpaRepository<IssueQuestion, UUID> {
  @EntityGraph(attributePaths = {"askedBy", "answeredBy"})
  List<IssueQuestion> findByIssueIdOrderByAskedAt(UUID issue);

  Optional<IssueQuestion> findByIssueIdAndAnswerIsNull(UUID issue);
}
