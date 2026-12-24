package com.ironman.config;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.nio.charset.StandardCharsets;

/** A password that somebody chooses. BCrypt holds 72 bytes, and a Bangla letter needs three. Empty is left to NotNull. */
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = NewPassword.Check.class)
public @interface NewPassword {
  String message() default "must have at least 8 characters, and not more than 72 (24 in Bangla)";

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};

  class Check implements ConstraintValidator<NewPassword, String> {
    @Override
    public boolean isValid(String password, ConstraintValidatorContext context) {
      return password == null
          || (password.length() >= 8 && password.getBytes(StandardCharsets.UTF_8).length <= 72);
    }
  }
}
