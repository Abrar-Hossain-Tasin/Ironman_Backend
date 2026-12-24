package com.ironman.repository;

import com.ironman.model.Piece;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.NativeQuery;

public interface PieceRepository extends JpaRepository<Piece, UUID> {

  interface Place {
    String getPlace();

    UUID getPerson();
  }

  /** Where a piece is now, and who has it. The view knows it for all pieces. */
  @NativeQuery("select place, person_id as person from piece_places where piece_id = ?1")
  Place findPlace(UUID piece);
}
