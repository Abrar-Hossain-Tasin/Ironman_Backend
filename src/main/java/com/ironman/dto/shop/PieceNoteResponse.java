package com.ironman.dto.shop;

import com.ironman.model.Care;
import com.ironman.model.ConditionMark;
import com.ironman.model.PhotoPurpose;
import com.ironman.model.Piece;
import com.ironman.model.PieceMark;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A piece of an order about which there is something to say. All others are where the order is.
 *
 * @param marks    what was on it before the work. The office also sees what was found during the work
 * @param refused  why nothing was done with it
 * @param later    it follows after the parcel, free of charge
 * @param question the newest one. The customer answers it while it has no answer
 */
public record PieceNoteResponse(UUID id, Integer tag, String clothing, String service, List<ConditionMark> marks, List<String> notes, List<String> foundInWork, Care care,
                                List<PhotoResponse> photos, QuestionResponse question, String refused, boolean later) {
  public static PieceNoteResponse from(Piece piece, boolean forOffice) {
    var before = piece.getConditions().stream().filter(condition -> !condition.isFoundInWork()).toList();
    return new PieceNoteResponse(piece.getId(), piece.getTagNumber(), piece.getItem().getClothingType().getName(), piece.getItem().getServiceCategory().getName(),
        before.stream().flatMap(condition -> condition.getMarks().stream()).distinct().toList(),
        before.stream().map(condition -> condition.getNote()).filter(Objects::nonNull).toList(),
        !forOffice ? List.of() : piece.getConditions().stream().filter(condition -> condition.isFoundInWork() && (!condition.getMarks().isEmpty() || condition.getNote() != null))
            .map(condition -> String.join(", ", condition.getMarks().stream().map(mark -> mark.name().replace('_', ' ')).toList())
                + (condition.getNote() == null ? "" : " “" + condition.getNote() + "”") + ", " + condition.getRecordedBy().getFullName()).toList(),
        piece.care(),
        piece.getPhotos().stream().filter(photo -> forOffice || photo.getPurpose() == PhotoPurpose.condition).map(photo -> PhotoResponse.from(photo, forOffice)).toList(),
        piece.getQuestions().stream().reduce((one, later) -> later).map(QuestionResponse::from).orElse(null),
        piece.getMark() == PieceMark.refused ? piece.getPriceReason() : null, piece.isLate());
  }

  public boolean saysSomething() {
    return !marks.isEmpty() || !notes.isEmpty() || !foundInWork.isEmpty() || !photos.isEmpty() || question != null || refused != null || later;
  }
}
