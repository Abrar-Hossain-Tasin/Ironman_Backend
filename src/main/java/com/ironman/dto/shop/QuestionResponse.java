package com.ironman.dto.shop;

import com.ironman.model.PieceQuestion;
import com.ironman.model.StainAnswer;
import java.time.Instant;
import java.util.UUID;

/** @param dueAt without an answer until then the piece is cleaned gently */
public record QuestionResponse(UUID id, String question, Instant dueAt, StainAnswer answer, Instant answeredAt) {
  public static QuestionResponse from(PieceQuestion question) {
    return new QuestionResponse(question.getId(), question.getQuestion(), question.getAnswerDueAt(), question.getAnswer(), question.getAnsweredAt());
  }
}
