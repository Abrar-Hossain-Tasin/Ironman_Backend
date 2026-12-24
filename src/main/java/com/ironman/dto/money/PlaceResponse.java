package com.ironman.dto.money;

import com.ironman.model.MoneyPlace;
import com.ironman.repository.MoneyPlaceRepository;
import java.math.BigDecimal;
import java.util.UUID;

/** So much money is here now. A delivery man or an envelope has a name. */
public record PlaceResponse(MoneyPlace place, UUID personId, String person, BigDecimal amount) {
  public static PlaceResponse from(MoneyPlaceRepository.Place place) {
    return new PlaceResponse(MoneyPlace.valueOf(place.getPlace()), place.getPersonId(), place.getPerson(), place.getAmount());
  }
}
