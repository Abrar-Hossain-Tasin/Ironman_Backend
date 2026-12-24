package com.ironman.repository;

import com.ironman.model.OrderNote;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderNoteRepository extends JpaRepository<OrderNote, UUID> {
  @EntityGraph(attributePaths = "writtenBy")
  List<OrderNote> findByOrderIdOrderByCreatedAtDesc(UUID order);
}
