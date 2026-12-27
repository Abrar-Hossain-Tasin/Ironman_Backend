package com.ironman.dto.shop;

import com.ironman.model.PartKind;
import java.time.Instant;
import java.util.UUID;

/**
 * Finished a moment ago, so a wrong tap can still be taken back.
 *
 * @param kind  only if the order has two parts
 * @param started into the machine, and not finished
 * @param until so long
 */
public record JustDoneResponse(UUID partId, String orderNumber, PartKind kind, boolean started, Instant since, Instant until) {}
