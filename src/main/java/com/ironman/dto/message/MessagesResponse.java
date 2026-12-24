package com.ironman.dto.message;

import com.ironman.model.MessageWay;
import java.time.LocalDate;
import java.util.List;

/**
 * @param toDo     of any day: what did not arrive, and who wants a call
 * @param messages of this day, the newest first
 * @param notLive  ways that are not switched on yet. Messages on them are written down, but nobody gets them
 */
public record MessagesResponse(LocalDate day, List<MessageResponse> toDo, List<MessageResponse> messages, List<MessageWay> notLive) {}
