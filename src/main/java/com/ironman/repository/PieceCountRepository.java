package com.ironman.repository;

import com.ironman.model.PieceCount;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PieceCountRepository extends JpaRepository<PieceCount, UUID> {}
