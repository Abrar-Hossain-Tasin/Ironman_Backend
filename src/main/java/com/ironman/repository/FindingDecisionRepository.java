package com.ironman.repository;

import com.ironman.model.FindingDecision;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FindingDecisionRepository extends JpaRepository<FindingDecision, UUID> {}
