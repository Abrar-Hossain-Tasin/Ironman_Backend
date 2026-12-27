package com.ironman.repository;

import com.ironman.model.TimeWindow;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface TimeWindowRepository extends JpaRepository<TimeWindow, Integer> {
  List<TimeWindow> findAllByOrderByStartsAt();

  Optional<TimeWindow> findFirstByStartsAtAndEndsAt(LocalTime from, LocalTime until);

  @Query("select coalesce(max(w.id), 0) from TimeWindow w")
  int findHighestId();

  List<TimeWindow> findByActiveTrueOrderByStartsAt();
}
