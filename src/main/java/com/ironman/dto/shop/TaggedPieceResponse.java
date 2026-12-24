package com.ironman.dto.shop;

import java.util.UUID;

/** Which order a loose piece belongs to, and where it should be. */
public record TaggedPieceResponse(ShopOrderResponse order, UUID pieceId, String place, String person) {}
