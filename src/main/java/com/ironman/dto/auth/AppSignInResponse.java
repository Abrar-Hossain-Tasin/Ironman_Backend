package com.ironman.dto.auth;

import com.ironman.dto.user.UserSummary;

/**
 * The app has no cookies, so it gets both tokens and keeps them itself.
 *
 * @param minutes how long the short token is good for
 */
public record AppSignInResponse(String accessToken, String refreshToken, long minutes, UserSummary user) {}
