package com.ironman.repository;

import com.ironman.model.Piece;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PieceRepository extends JpaRepository<Piece, UUID> {}
