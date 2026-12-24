package com.ironman.repository;

import com.ironman.model.TimeWindow;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TimeWindowRepository extends JpaRepository<TimeWindow, Integer> {
  List<TimeWindow> findAllByOrderByStartsAt();

  List<TimeWindow> findByActiveTrueOrderByStartsAt();
}
