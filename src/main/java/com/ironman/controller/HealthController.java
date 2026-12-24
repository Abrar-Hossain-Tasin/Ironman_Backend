package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import java.time.Instant;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/health")
@Needs(Right.OPEN)
public class HealthController {
  @GetMapping
  public Map<String, Object> health() {
    return Map.of("status", "ok", "service", "ironman-backend", "timestamp", Instant.now());
  }
}
