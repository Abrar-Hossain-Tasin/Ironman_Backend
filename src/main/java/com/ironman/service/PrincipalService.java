package com.ironman.service;

import com.ironman.model.User;
import java.util.UUID;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

/** Who sent this request. It always comes from the sign-in, never from something that the request says. */
@Service
public class PrincipalService {
  public User currentUser() {
    var signedIn = SecurityContextHolder.getContext().getAuthentication();
    if (signedIn != null && signedIn.getPrincipal() instanceof User user) {
      return user;
    }
    throw new AuthenticationCredentialsNotFoundException("Please sign in.");
  }

  /** The sign-in of this phone or browser. */
  public UUID currentSessionId() {
    currentUser();
    return (UUID) SecurityContextHolder.getContext().getAuthentication().getDetails();
  }
}
