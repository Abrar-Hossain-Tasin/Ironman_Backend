package com.ironman.dto.shop;

import com.ironman.model.Finish;
import com.ironman.model.LaundryOrder;
import com.ironman.model.Piece;
import java.util.UUID;

/** A piece that goes its own way: it waits for an answer, comes back from the packer, or follows after the parcel. */
public record SinglePieceResponse(ShopOrderResponse.Heading order, UUID itemId, String clothing, String service, Finish finish, String notes,
                                  ShopOrderResponse.Piece piece) {
  public static SinglePieceResponse from(LaundryOrder order, Piece piece) {
    var item = piece.getItem();
    return new SinglePieceResponse(ShopOrderResponse.Heading.from(order), item.getId(), item.getClothingType().getName(), item.getServiceCategory().getName(),
        item.getFinish(), item.getNotes(), ShopOrderResponse.Piece.from(piece));
  }
}
