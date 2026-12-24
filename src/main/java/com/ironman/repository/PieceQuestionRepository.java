package com.ironman.repository;

import com.ironman.model.PieceQuestion;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PieceQuestionRepository extends JpaRepository<PieceQuestion, UUID> {
  @Query("select q.id from PieceQuestion q where q.answer is null and q.answerDueAt < ?1")
  List<UUID> findOverdue(Instant now);

  @Query("select q.piece.order.id from PieceQuestion q where q.id = ?1")
  Optional<UUID> findOrder(UUID question);
}
