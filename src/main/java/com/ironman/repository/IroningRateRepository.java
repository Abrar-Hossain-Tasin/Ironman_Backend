package com.ironman.repository;

import com.ironman.model.IroningRate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IroningRateRepository extends JpaRepository<IroningRate, UUID> {
  List<IroningRate> findByOrderByEffectiveFromDesc();

  Optional<IroningRate> findByClothingTypeIdAndEffectiveToIsNull(UUID clothingType);

  Optional<IroningRate> findFirstByClothingTypeIdOrderByEffectiveFrom(UUID clothingType);
}
