package com.ironman.dto.shop;

import com.ironman.model.OrderPart;
import com.ironman.model.PartKind;
import java.time.Instant;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Finished a moment ago, so a wrong tap can still be taken back.
 *
 * @param kind  only if the order has two parts
 * @param started into the machine, and not finished
 * @param clothes what is in it, because nobody knows the numbers by heart
 * @param until so long
 */
public record JustDoneResponse(UUID partId, String orderNumber, PartKind kind, boolean started, List<Clothes> clothes, Instant since, Instant until) {
  public record Clothes(String clothing, int pieces) {
    public static List<Clothes> of(OrderPart part) {
      var counts = new TreeMap<String, Integer>();
      part.piecesHere().forEach(piece -> counts.merge(piece.getItem().getClothingType().getName(), 1, Integer::sum));
      return counts.entrySet().stream().map(one -> new Clothes(one.getKey(), one.getValue())).toList();
    }
  }
}
