package com.ironman.config;

import com.ironman.service.PrincipalService;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Checks the right of an address before anything else of the request is read. */
@Component
@RequiredArgsConstructor
public class RightsCheck implements HandlerInterceptor, WebMvcConfigurer {
  private final PrincipalService principalService;

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry.addInterceptor(this);
  }

  @Override
  public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
    // The answer to an error, and the end of a live stream, belong to a request that was checked already.
    if (request.getDispatcherType() == DispatcherType.REQUEST && handler instanceof HandlerMethod address) {
      Right right = neededFor(address);
      if (right != Right.OPEN && !right.allows(principalService.currentUser().getRole())) {
        throw new AccessDeniedException("Your account may not do this.");
      }
    }
    return true;
  }

  public static Right neededFor(HandlerMethod address) {
    Needs needs = address.getMethodAnnotation(Needs.class);
    if (needs == null) {
      needs = AnnotatedElementUtils.findMergedAnnotation(address.getBeanType(), Needs.class);
    }
    if (needs == null) {
      throw new IllegalStateException("Nobody decided who may use " + address);
    }
    return needs.value();
  }
}
