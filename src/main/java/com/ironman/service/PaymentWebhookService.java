package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.PaymentWebhookProperties;
import com.ironman.dto.payment.BkashRequest;
import com.ironman.dto.payment.PaymentWebhookResponse;
import com.ironman.dto.payment.PaymentWebhookSettlementRequest;
import com.ironman.model.LaundryOrder;
import com.ironman.model.PaidWith;
import com.ironman.model.Payment;
import com.ironman.model.PaymentWebhookEvent;
import com.ironman.model.PaymentWebhookStatus;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.PaymentRepository;
import com.ironman.repository.PaymentWebhookEventRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * Messages of a payment company about money that has arrived. Switched off: without a signing secret in the settings
 * every message is refused. When it is switched on, the payment still waits for the accounts admin, like a number that
 * the customer has typed.
 */
@Service
@RequiredArgsConstructor
public class PaymentWebhookService {
  private final PaymentWebhookEventRepository events;
  private final PaymentWebhookSignatureVerifier signatureVerifier;
  private final PaymentWebhookProperties properties;
  private final LaundryOrderRepository orderRepository;
  private final PaymentRepository paymentRepository;
  private final MoneyService moneyService;
  private final ObjectMapper objectMapper;

  @Transactional
  public PaymentWebhookResponse settle(String provider, String rawPayload, HttpHeaders headers) {
    var verified = signatureVerifier.verify(provider, rawPayload, headers);
    PaymentWebhookSettlementRequest request = parse(rawPayload);
    String key = firstNonBlank(verified.idempotencyKey(), verified.eventId(), request.eventId(), request.transactionId());
    PaymentWebhookEvent event = events.findByProviderAndIdempotencyKey(verified.provider(), key).orElseGet(() -> {
      var created = new PaymentWebhookEvent();
      created.setProvider(verified.provider());
      created.setEventId(firstNonBlank(verified.eventId(), request.eventId()));
      created.setIdempotencyKey(key);
      created.setPayloadSha256(verified.payloadSha256());
      created.setSignatureHeader(verified.signature());
      created.setRawPayload(rawPayload);
      return events.save(created);
    });
    return process(event, request);
  }

  @Transactional
  public void retry(UUID eventId) {
    events.findById(eventId).ifPresent(event -> process(event, parse(event.getRawPayload())));
  }

  private PaymentWebhookResponse process(PaymentWebhookEvent event, PaymentWebhookSettlementRequest request) {
    if (event.getStatus() == PaymentWebhookStatus.processed || event.getStatus() == PaymentWebhookStatus.duplicate) {
      return PaymentWebhookResponse.from(event, "Handled already");
    }
    event.setAttemptCount(event.getAttemptCount() + 1);
    var order = orderRepository.findForUpdate(request.orderId()).orElse(null);
    String problem = problem(event, order, request);
    if (problem != null) {
      event.setLastError(problem);
      boolean again = event.getAttemptCount() < properties.getMaxAttempts();
      event.setStatus(again ? PaymentWebhookStatus.retry_scheduled : PaymentWebhookStatus.failed);
      event.setNextRetryAt(again ? Instant.now().plus(properties.getRetryBaseDelay().multipliedBy(1L << (event.getAttemptCount() - 1))) : null);
      return PaymentWebhookResponse.from(event, "Not possible now");
    }
    event.setOrder(order);
    event.setLastError(null);
    event.setNextRetryAt(null);
    event.setProcessedAt(Instant.now());
    if (paymentRepository.isKnown(request.transactionId().trim())) {
      event.setStatus(PaymentWebhookStatus.duplicate);
      return PaymentWebhookResponse.from(event, "This number is known");
    }
    var payment = new Payment();
    payment.setOrder(order);
    payment.setMethod(PaidWith.bkash);
    payment.setAmount(request.amount());
    payment.setPaidByName(order.getCustomer().getFullName());
    payment.setCollectedBy(order.getCustomer());
    payment.setPaymentReference(request.transactionId().trim().toUpperCase(Locale.ROOT));
    payment.setPayerPhone(request.payerPhone());
    payment.setNotes("Message of " + event.getProvider());
    event.setPayment(paymentRepository.save(payment));
    event.setStatus(PaymentWebhookStatus.processed);
    return PaymentWebhookResponse.from(event, "Saved");
  }

  private String problem(PaymentWebhookEvent event, LaundryOrder order, PaymentWebhookSettlementRequest request) {
    if (!event.getProvider().equals(PaidWith.bkash.name())) {
      return "Only bKash can be paid with";
    }
    if (order == null) {
      return "There is no such order";
    }
    BigDecimal due = moneyService.of(order).due();
    return request.amount().compareTo(due) > 0 && !paymentRepository.isKnown(request.transactionId().trim()) ? "Only " + due + " are due" : null;
  }

  private PaymentWebhookSettlementRequest parse(String rawPayload) {
    PaymentWebhookSettlementRequest request;
    try {
      request = objectMapper.readValue(rawPayload, PaymentWebhookSettlementRequest.class);
    } catch (JacksonException ex) {
      throw new BadRequestException("Invalid webhook payload");
    }
    if (request.orderId() == null || request.amount() == null || request.amount().signum() <= 0
        || request.transactionId() == null || !request.transactionId().matches(BkashRequest.NUMBER)) {
      throw new BadRequestException("The order, a positive amount and the transaction number are needed");
    }
    return request;
  }

  private static String firstNonBlank(String... values) {
    return Arrays.stream(values).filter(value -> value != null && !value.isBlank()).findFirst().map(String::trim).orElse(null);
  }
}
