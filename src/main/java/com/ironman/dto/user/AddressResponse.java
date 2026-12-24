package com.ironman.dto.user;

import com.ironman.model.Address;
import com.ironman.model.ContactWay;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record AddressResponse(
    UUID id,
    String label,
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
    boolean defaultAddress
) {
  public static AddressResponse from(Address address) {
    return new AddressResponse(
        address.getId(),
        address.getLabel(),
        address.getAddressLine1(),
        address.getAddressLine2(),
        address.getArea().getId(),
        address.getArea().getName(),
        address.getCity(),
        address.getPostalCode(),
        address.getLatitude(),
        address.getLongitude(),
        address.getContactWay(),
        address.getPeople(),
        address.isDefaultAddress()
    );
  }
}
