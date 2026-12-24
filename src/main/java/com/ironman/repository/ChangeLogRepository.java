package com.ironman.repository;

import com.ironman.model.ChangeLogEntry;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChangeLogRepository extends JpaRepository<ChangeLogEntry, Long> {}
