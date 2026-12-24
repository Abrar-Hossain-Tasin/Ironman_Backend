package com.ironman.repository;

import com.ironman.model.PieceCondition;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PieceConditionRepository extends JpaRepository<PieceCondition, UUID> {}
