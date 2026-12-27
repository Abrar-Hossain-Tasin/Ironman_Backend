package com.ironman.config;

import jakarta.persistence.PersistenceException;
import java.net.URI;
import static java.util.Map.entry;

import java.util.Map;
import org.postgresql.util.PSQLException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.transaction.TransactionException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MultipartException;

@RestControllerAdvice
public class GlobalExceptionHandler {
  /** Two people wanted the same two things in different order. One of them has to try again. */
  private static final String DEADLOCK = "40P01";
  /** How a field is called on the page. */
  private static final Map<String, String> FIELDS = Map.ofEntries(
      entry("addressLine1", "House, road, block"),
      entry("addressLine2", "Floor, flat, gate"),
      entry("label", "Address name"),
      entry("people", "Who else may hand over or receive"),
      entry("areaId", "Area"),
      entry("fullName", "Name"),
      entry("phone", "Phone number"),
      entry("password", "Password"),
      entry("newPassword", "Password"),
      entry("reason", "Reason"),
      entry("amount", "Amount"),
      entry("quantity", "Number of pieces"),
      entry("bagNumber", "Bag number"),
      entry("transactionId", "Transaction number"),
      entry("receivedBy", "Who has received it?"),
      entry("text", "Text"),
      entry("body", "Text"),
      entry("title", "Title"));

  @ExceptionHandler(NotFoundException.class)
  ProblemDetail notFound(NotFoundException ex) {
    return problem(HttpStatus.NOT_FOUND, "Resource not found", ex.getMessage());
  }

  @ExceptionHandler(BadRequestException.class)
  ProblemDetail badRequest(BadRequestException ex) {
    return problem(HttpStatus.BAD_REQUEST, "Invalid request", ex.getMessage());
  }

  /** The phone stops sending it, shows it in red, and the office has it on its list. */
  @ExceptionHandler(KeptTapException.class)
  ProblemDetail keptForTheOffice(KeptTapException ex) {
    var problem = problem(HttpStatus.CONFLICT, "Not possible any more", ex.getMessage());
    problem.setProperty("kept", true);
    problem.setProperty("rule", ex.getRule()); // with some of them he can help himself
    return problem;
  }

  @ExceptionHandler(UnauthorizedException.class)
  ProblemDetail unauthorized(UnauthorizedException ex) {
    return problem(HttpStatus.UNAUTHORIZED, "Unauthorized", ex.getMessage());
  }

  /** An address that needs a sign-in was asked without one. */
  @ExceptionHandler(AuthenticationException.class)
  ProblemDetail notSignedIn(AuthenticationException ex) {
    return problem(HttpStatus.UNAUTHORIZED, "Unauthorized", ex.getMessage());
  }

  @ExceptionHandler(TooManyRequestsException.class)
  ResponseEntity<ProblemDetail> tooMany(TooManyRequestsException ex) {
    return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
        .header(HttpHeaders.RETRY_AFTER, String.valueOf(Math.max(1, ex.getWaitTime().toSeconds())))
        .body(problem(HttpStatus.TOO_MANY_REQUESTS, "Too Many Requests", ex.getMessage()));
  }

  /** Two people changed the same thing at the same moment. The first one counts. */
  @ExceptionHandler(OptimisticLockingFailureException.class)
  ProblemDetail somebodyWasFaster(OptimisticLockingFailureException ex) {
    return problem(HttpStatus.CONFLICT, "Not possible",
        "Somebody else changed this a moment ago. Load the page again and check.");
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  ProblemDetail validation(MethodArgumentNotValidException ex) {
    var wrong = ex.getBindingResult().getFieldErrors().stream().findFirst();
    var problem = problem(HttpStatus.BAD_REQUEST, "Validation failed", wrong.map(GlobalExceptionHandler::inWords).orElse("Please check what you have entered."));
    wrong.ifPresent(error -> problem.setProperty("field", error.getField()));
    return problem;
  }

  /** The pages check most of it before. What still comes here is read by a person, not by a programmer. */
  private static String inWords(FieldError error) {
    String field = FIELDS.get(error.getField().substring(error.getField().lastIndexOf('.') + 1));
    String at = field == null ? "" : " (" + field + ")";
    return switch (error.getCode() == null ? "" : error.getCode()) {
      case "NotNull", "NotBlank", "NotEmpty" -> "Something is missing. Please fill in everything that is needed." + at;
      case "Size" -> aboutTheLength(error) + at;
      case "Email" -> "Please enter a complete email address.";
      case "Pattern", "SaysWhy" -> error.getDefaultMessage();
      case "WholeTaka" -> "Please enter a whole number, without a comma or point." + at;
      case "Digits", "DecimalMin", "DecimalMax", "Min", "Max", "Positive", "PositiveOrZero" -> "This number is not possible. Please check it." + at;
      default -> "Please check what you have entered." + at;
    };
  }

  private static String aboutTheLength(FieldError error) {
    // The numbers of the rule come behind the name of the field, in the order of the alphabet: max, min
    Object[] rule = error.getArguments();
    if (!(error.getRejectedValue() instanceof String text) || rule == null || rule.length < 3) {
      return "This text is too short or too long.";
    }
    return rule[1] instanceof Integer most && text.length() > most ? "This text is too long. At most " + most + " letters fit."
        : "This text is too short. It needs at least " + rule[2] + " letters.";
  }

  @ExceptionHandler(AccessDeniedException.class)
  ProblemDetail accessDenied(AccessDeniedException ex) {
    return problem(HttpStatus.FORBIDDEN, "Access denied", ex.getMessage());
  }

  /** No file, or one that is too big. */
  @ExceptionHandler(MultipartException.class)
  ProblemDetail noFile(MultipartException ex) {
    return problem(HttpStatus.BAD_REQUEST, "Invalid request", "The photo did not arrive, or it is too big. Please take it again.");
  }

  /** The database refused, because a rule was broken. All other database errors stay server errors. */
  @ExceptionHandler({DataAccessException.class, PersistenceException.class, TransactionException.class})
  ProblemDetail databaseRule(RuntimeException ex) {
    for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
      if (cause instanceof PSQLException refused && refused.getServerErrorMessage() != null
          && (refused.getSQLState().startsWith(DatabaseRules.BROKEN_RULE) || refused.getSQLState().equals(DEADLOCK))) {
        var problem = problem(HttpStatus.CONFLICT, "Not possible",
            DatabaseRules.meaning(ex).orElse("This is not possible, or somebody else was faster. Load the page again and check."));
        problem.setProperty("rule", refused.getServerErrorMessage().getConstraint());
        return problem;
      }
    }
    throw ex;
  }

  private ProblemDetail problem(HttpStatus status, String title, String detail) {
    var problem = ProblemDetail.forStatusAndDetail(status, detail);
    problem.setTitle(title);
    problem.setType(URI.create("https://api.ironman.local/problems/" + status.value()));
    return problem;
  }
}
