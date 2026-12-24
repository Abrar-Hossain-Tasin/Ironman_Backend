package com.ironman.dto.auth;

import com.fasterxml.jackson.annotation.JsonInclude;

/** @param testCode the code itself, but only on a computer for testing, where nothing is sent */
public record CodeSentResponse(
    String message,
    @JsonInclude(JsonInclude.Include.NON_NULL) String testCode
) {}
