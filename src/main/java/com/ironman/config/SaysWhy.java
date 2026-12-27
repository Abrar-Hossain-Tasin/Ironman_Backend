package com.ironman.config;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** A reason that somebody can read later. A dot or a single letter explains nothing, also not for money that is missing. */
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = SaysWhy.Check.class)
public @interface SaysWhy {
  int LETTERS = 3;

  String message() default "Please write in a few words why.";

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};

  class Check implements ConstraintValidator<SaysWhy, String> {
    /** The signs over and under Bangla letters count too: "দেরি" has two letters and two signs. */
    @Override
    public boolean isValid(String text, ConstraintValidatorContext context) {
      return text != null && text.codePoints().filter(one -> Character.isLetter(one) || Character.getType(one) == Character.COMBINING_SPACING_MARK
          || Character.getType(one) == Character.NON_SPACING_MARK).count() >= LETTERS;
    }
  }
}
