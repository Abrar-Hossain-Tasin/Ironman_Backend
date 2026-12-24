package com.ironman.dto.auth;

/**
 * Where somebody signs in.
 *
 * @param device     for people, for example "Chrome, Android"
 * @param appVersion empty for the website
 */
public record SignInPlace(String client, String device, String appVersion) {
  public static SignInPlace website(String device) {
    return new SignInPlace("website", device, null);
  }

  public static SignInPlace app(String device, String version) {
    return new SignInPlace("app", device, version);
  }
}
