package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.dto.order.OrderItemResponse;
import com.ironman.dto.payment.Money;
import com.ironman.dto.payment.PaymentResponse;
import com.ironman.dto.payment.PaymentState;
import com.ironman.dto.payment.Receipt;
import com.ironman.model.LaundryOrder;
import com.ironman.model.OrderReceipt;
import com.ironman.model.PieceCount;
import com.ironman.model.ShopSettings;
import com.ironman.model.Stop;
import com.ironman.model.StopKind;
import com.ironman.model.User;
import com.ironman.repository.OrderReceiptRepository;
import com.ironman.repository.PaymentRepository;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** An order has one receipt number for ever, however often the receipt is printed. */
@Service
@RequiredArgsConstructor
public class ReceiptService {
  private final PrincipalService principalService;
  private final OrderAccess orderAccess;
  private final MoneyService moneyService;
  private final PaymentRepository paymentRepository;
  private final OrderReceiptRepository receiptRepository;
  private final SettingsService settingsService;

  /** The order is locked, so that two people at once do not make two numbers. */
  @Transactional
  public Receipt of(UUID orderId) {
    LaundryOrder order = orderAccess.loadForUpdate(orderId);
    Money money = moneyService.of(order);
    if (money.paid().signum() == 0 && order.getDeliveredAt() == null) {
      throw new BadRequestException("There is a receipt as soon as something is paid.");
    }
    OrderReceipt receipt = receiptRepository.findByOrderId(orderId).orElseGet(() -> {
      var created = new OrderReceipt();
      created.setOrder(order);
      created.setReceiptNumber(receiptRepository.nextNumber());
      created.setGeneratedBy(principalService.currentUser());
      return receiptRepository.save(created);
    });
    Stop visit = order.visit(StopKind.delivery);
    User customer = order.getCustomer();
    boolean delivered = order.getDeliveredAt() != null;
    PieceCount count = order.doorCount();
    List<PaymentResponse> payments = paymentRepository.findByOrderIdOrderByCollectedAtDesc(orderId).stream().map(PaymentResponse::from)
        .filter(payment -> payment.state() == PaymentState.received || payment.state() == PaymentState.to_check).toList();
    ShopSettings shop = settingsService.numbers();
    return new Receipt(receipt.getReceiptNumber(), receipt.getGeneratedAt(), customer.getLanguage(), PhoneNumbers.local(shop.getShopPhone()), shop.getShopEmail(), customer.getFullName(), customer.getPhone(),
        customer.getEmail(), customer.isEmailVerified(), visit.getAddressLine1() + ", " + visit.getArea().getName() + ", " + visit.getCity(),
        delivered ? visit.getDeliveryMan().getFullName() : null, visit.getReceivedByName(), order.getOrderNumber(), order.getCreatedAt(),
        order.getPickedUpAt(), count == null ? null : count.getCountedBy().getFullName(), count == null ? null : count.getAgreedName(), order.getBagNumber(), order.getDeliveredAt(), order.getItems().stream().map(OrderItemResponse::from).filter(line -> line.pieces() == null || line.pieces() > 0).toList(),
        order.getServicesTotal(), order.getDeliveryCharge(), order.getExtraTripCharge(), order.getSameDayCharge(), order.getDiscountAmount(), order.getCreditAmount(),
        order.getTotalAmount(), payments, money);
  }
}
