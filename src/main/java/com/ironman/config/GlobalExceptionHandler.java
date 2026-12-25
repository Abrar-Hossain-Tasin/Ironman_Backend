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
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MultipartException;

@RestControllerAdvice
public class GlobalExceptionHandler {
  /** Two people wanted the same two things in different order. One of them has to try again. */
  private static final String DEADLOCK = "40P01";
  /** What a rule means for the person. All other rules get the general text. */
  private static final Map<String, String> RULES = Map.ofEntries(
      entry("window_is_full", "This time is full. Please choose another one."),
      entry("day_is_full", "Too many pieces are promised for this return day already. Please choose a later one."),
      entry("day_is_off", "The shop is closed on this day. Please choose another one."),
      entry("coupon_is_used_up", "This coupon has been used up."),
      entry("bag_number_in_use", "Another order still has this bag number. Please look at the number on the bag again."),
      entry("bkash_number_once", "This bKash number has been used already. Please look at the message of bKash again."),
      entry("condition_before_work", "The work on this piece had begun already. Please write it down as found during the work."),
      entry("tag_number_in_use", "This tag is on another piece. Please look at the number again."),
      entry("slip_number_once", "This slip number has been used already. Please look at the slip again."),
      entry("envelope_expects_his_cash", "The list has changed a moment ago. Please look again."),
      entry("refund_not_more_than_paid", "This is more than was paid for the order."),
      entry("day_is_closed", "The money of this day is closed. Please write it down for today."),
      entry("day_is_not_over", "Today can be closed from tomorrow on."),
      entry("closing_needs_envelopes", "A delivery man still has cash or change of this day without an envelope."),
      entry("closing_needs_counts", "An envelope of this day is not counted yet."),
      entry("closing_needs_explanations", "A difference of this day has no explanation yet."),
      entry("customer_has_open_order", "An order is still open. You can delete the account when everything is back and closed. That is two days after the return."),
      entry("customer_has_open_money", "Money is still due, to you or to us. Please call us, then you can delete the account."),
      entry("closing_needs_bkash_checks", "A bKash number of this day is not checked yet."));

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
    String detail = ex.getBindingResult().getFieldErrors().stream()
        .findFirst()
        .map(error -> error.getField() + " " + error.getDefaultMessage())
        .orElse("Validation failed");
    return problem(HttpStatus.BAD_REQUEST, "Validation failed", detail);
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
        String rule = refused.getServerErrorMessage().getConstraint();
        var problem = problem(HttpStatus.CONFLICT, "Not possible", RULES.getOrDefault(rule == null ? "" : rule,
            "This is not possible, or somebody else was faster. Load the page again and check."));
        problem.setProperty("rule", rule);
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
