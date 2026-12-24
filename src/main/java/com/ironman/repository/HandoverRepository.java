package com.ironman.repository;

import com.ironman.model.Handover;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface HandoverRepository extends JpaRepository<Handover, UUID> {}
