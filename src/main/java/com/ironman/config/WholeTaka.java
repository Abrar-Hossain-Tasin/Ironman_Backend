package com.ironman.config;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.math.BigDecimal;

/** Nobody pays half a taka in cash, so a price, a charge and a credit have none. 40 and 40.00 are the same. Empty is left to NotNull. */
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = WholeTaka.Check.class)
public @interface WholeTaka {
  String message() default "has to be a whole number";

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};

  class Check implements ConstraintValidator<WholeTaka, BigDecimal> {
    @Override
    public boolean isValid(BigDecimal taka, ConstraintValidatorContext context) {
      return isWhole(taka);
    }

    public static boolean isWhole(BigDecimal taka) {
      return taka == null || taka.stripTrailingZeros().scale() <= 0;
    }
  }
}
