package com.ironman.dto.claim;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** What the customer says to a question about a report. "1500" is an answer too. */
public record IssueAnswerRequest(@NotBlank @Size(max = 500) String text) {}
