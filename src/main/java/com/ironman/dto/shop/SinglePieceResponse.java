package com.ironman.dto.shop;

import com.ironman.model.Finish;
import com.ironman.model.LaundryOrder;
import com.ironman.model.Piece;
import com.ironman.model.PieceMark;
import java.util.UUID;

/**
 * A piece that goes its own way: it waits for an answer, comes back from the packer, or follows after the parcel.
 *
 * @param lastPlace    where it was when somebody missed it, and who had it. Only for a piece that nobody finds
 * @param chooseIroner nobody is chosen yet, so whoever finishes the cleaning has to say who irons it
 */
public record SinglePieceResponse(ShopOrderResponse.Heading order, UUID itemId, String clothing, String service, Finish finish, String notes,
                                  ShopOrderResponse.Piece piece, boolean chooseIroner, String lastPlace, String lastPerson) {
  public static SinglePieceResponse from(LaundryOrder order, Piece piece) {
    var item = piece.getItem();
    return new SinglePieceResponse(ShopOrderResponse.Heading.from(order), item.getId(), item.getClothingType().getName(), item.getServiceCategory().getName(),
        item.getFinish(), item.getNotes(), ShopOrderResponse.Piece.from(piece),
        piece.getMark() == PieceMark.again_cleaning && piece.needsIroning() && piece.ironedBy() == null,
        piece.getLastPlace(), piece.getLastPerson() == null ? null : piece.getLastPerson().getFullName());
  }
}
