package com.ironman.dto.user;

import jakarta.validation.constraints.Size;

/** @param token the address of this app at Firebase. Empty, if the person wants no messages on this phone */
public record PushTokenRequest(@Size(max = 4096) String token) {}
