package com.ironman.dto.delivery;

import com.ironman.model.PhoneAction;
import com.ironman.model.StopKind;
import com.ironman.model.ToCheck;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Something that a delivery man did without internet, and that did not fit when it came here.
 *
 * @param wasDone the step counts, only the amounts differ
 * @param typed   what the phone sent
 */
public record LateTapResponse(UUID id, String deliveryMan, String phone, String action, UUID orderId, String orderNumber, StopKind visit,
                              Instant doneAt, Instant receivedAt, boolean wasDone, ToCheck why, String reason, Map<String, Object> typed) {
  public static LateTapResponse from(PhoneAction tap) {
    var order = tap.getOrder();
    return new LateTapResponse(tap.getId(), tap.getUser().getFullName(), tap.getUser().getPhone(), tap.getAction(),
        order == null ? null : order.getId(), order == null ? null : order.getOrderNumber(),
        tap.getStop() == null ? null : tap.getStop().getKind(), tap.getDoneAt(), tap.getReceivedAt(), tap.isWasDone(), tap.getToCheck(),
        tap.reason(), tap.getInput());
  }
}
