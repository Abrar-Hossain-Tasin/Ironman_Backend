package com.ironman.repository;

import com.ironman.model.OwnerMessage;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OwnerMessageRepository extends JpaRepository<OwnerMessage, OwnerMessage.Key> {
  List<OwnerMessage> findByUserId(UUID userId);
}
