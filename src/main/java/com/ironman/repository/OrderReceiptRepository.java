package com.ironman.repository;

import com.ironman.model.OrderReceipt;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.NativeQuery;

public interface OrderReceiptRepository extends JpaRepository<OrderReceipt, UUID> {
  Optional<OrderReceipt> findByOrderId(UUID orderId);

  /** Asked last, like the number of an order. */
  @NativeQuery("select next_number('receipt')")
  String nextNumber();
}
