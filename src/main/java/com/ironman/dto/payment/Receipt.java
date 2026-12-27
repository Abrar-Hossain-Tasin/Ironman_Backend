package com.ironman.dto.payment;

import com.ironman.dto.order.OrderItemResponse;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** What stands on the receipt. The numbers are the ones of the order now, not of the booking. */
public record Receipt(
    String number,
    Instant issuedAt,
    String language,
    String shopPhone,
    String shopEmail,
    String customer,
    String phone,
    String email,
    boolean emailConfirmed,
    String address,
    String broughtBy,
    String receivedBy,
    String orderNumber,
    Instant bookedAt,
    Instant pickedUpAt,
    String countedBy,
    String agreedBy,
    String bagNumber,
    Instant deliveredAt,
    List<OrderItemResponse> lines,
    BigDecimal services,
    BigDecimal deliveryCharge,
    BigDecimal extraTrips,
    BigDecimal sameDay,
    BigDecimal discount,
    BigDecimal credit,
    BigDecimal total,
    List<PaymentResponse> payments,
    Money money
) {
  public int pieces() {
    return lines.stream().mapToInt(line -> line.pieces() == null ? line.quantity() : line.pieces()).sum();
  }

  /** Everything is paid, and every bKash number was found. */
  public boolean isPaid() {
    return money.due().signum() <= 0 && money.notChecked().signum() == 0;
  }
}
