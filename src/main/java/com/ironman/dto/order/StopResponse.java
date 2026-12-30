package com.ironman.dto.order;

import com.ironman.model.ContactWay;
import com.ironman.model.Stop;
import com.ironman.model.StopKind;
import com.ironman.model.StopState;
import com.ironman.model.User;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** One visit to the door. */
public record StopResponse(
    UUID id,
    StopKind kind,
    int tripNumber,
    LocalDate day,
    int windowId,
    String startsAt,
    String endsAt,
    StopState state,
    UUID deliveryManId,
    String deliveryMan,
    BigDecimal charge,
    Place place,
    Instant onTheWayAt,
    Instant arrivedAt,
    Instant firstCallAt,
    Instant secondCallAt,
    Instant finishedAt,
    boolean shopAtFault,
    String receivedByName,
    String deliveryManPhone
) {
  /** Empty for who may not see addresses. Where the delivery man stood when he finished is in it as well. */
  public record Place(
      String contactName,
      String contactPhone,
      String addressLine1,
      String addressLine2,
      UUID areaId,
      String area,
      String city,
      String postalCode,
      BigDecimal latitude,
      BigDecimal longitude,
      ContactWay contactWay,
      List<String> people,
      BigDecimal stoodAtLatitude,
      BigDecimal stoodAtLongitude
  ) {}

  public static StopResponse from(Stop stop, boolean withPlace) {
    return from(stop, withPlace, false);
  }

  /** @param withPhone the office can call the delivery man from the page of the order. A customer never gets his number here */
  public static StopResponse from(Stop stop, boolean withPlace, boolean withPhone) {
    User man = stop.getDeliveryMan();
    return new StopResponse(
        stop.getId(),
        stop.getKind(),
        stop.getTripNumber(),
        stop.getDay(),
        stop.getWindow().getId(),
        stop.getWindow().getStartsAt().toString(),
        stop.getWindow().getEndsAt().toString(),
        stop.getState(),
        man == null ? null : man.getId(),
        man == null ? null : man.getFullName(),
        stop.getCharge(),
        withPlace ? placeOf(stop) : null,
        stop.getOnTheWayAt(),
        stop.getArrivedAt(),
        stop.getFirstCallAt(),
        stop.getSecondCallAt(),
        stop.getFinishedAt(),
        stop.isShopAtFault(),
        stop.getReceivedByName(),
        withPhone && man != null ? man.getPhone() : null
    );
  }

  private static Place placeOf(Stop stop) {
    return new Place(
        stop.getContactName(),
        stop.getContactPhone(),
        stop.getAddressLine1(),
        stop.getAddressLine2(),
        stop.getArea().getId(),
        stop.getArea().getName(),
        stop.getCity(),
        stop.getPostalCode(),
        stop.getLatitude(),
        stop.getLongitude(),
        stop.getContactWay(),
        stop.getPeople(),
        stop.getFinishedLatitude(),
        stop.getFinishedLongitude()
    );
  }
}
