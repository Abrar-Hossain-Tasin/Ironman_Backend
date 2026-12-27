package com.ironman.config;

import static java.util.Map.entry;

import jakarta.persistence.EntityManagerFactory;
import java.util.Map;
import java.util.Optional;
import org.postgresql.util.PSQLException;
import org.springframework.boot.transaction.autoconfigure.TransactionManagerCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.orm.jpa.EntityManagerFactoryUtils;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.TransactionExecution;
import org.springframework.transaction.TransactionExecutionListener;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Some rules of the database look at several rows and are checked at the end of a transaction. This
 * asks for that check just before every commit, so that a refusal still says which rule was broken.
 */
@Configuration
public class DatabaseRules {
  /** PostgreSQL's error numbers for unique, foreign key, not null and check begin like this. */
  static final String BROKEN_RULE = "23";
  /** What a rule means for the person. All other rules get the general text. */
  private static final Map<String, String> RULES = Map.ofEntries(
      entry("window_is_full", "This time is full. Please choose another one."),
      entry("day_is_full", "Too many pieces are promised for this return day already. Please choose a later one."),
      entry("same_day_is_full", "Too many pieces are promised for the same day already. Please choose a later return day."),
      entry("day_is_off", "The shop is closed on this day. Please choose another one."),
      entry("coupon_is_used_up", "This coupon has been used up."),
      entry("bag_number_in_use", "Another order still has this bag number. Please look at the number on the bag again."),
      entry("bkash_number_once", "This transaction number (TrxID) has been used already. Please look at the message of bKash again."),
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

  @Bean
  TransactionManagerCustomizer<JpaTransactionManager> checkRulesBeforeCommit(EntityManagerFactory factory) {
    return manager -> manager.addListener(new TransactionExecutionListener() {
      @Override
      public void afterBegin(TransactionExecution transaction, Throwable failure) {
        if (failure == null && !transaction.isReadOnly() && TransactionSynchronizationManager.isSynchronizationActive()) {
          TransactionSynchronizationManager.registerSynchronization(checkRules(factory));
        }
      }
    });
  }

  /** Whether the database said no because of a rule, and not because something is broken. */
  public static boolean isRefusal(Throwable ex) {
    for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
      if (cause instanceof PSQLException refused && refused.getSQLState() != null && refused.getSQLState().startsWith(BROKEN_RULE)) {
        return true;
      }
    }
    return false;
  }

  /** The name of the rule that was broken. Empty: it was no rule, or one without a name. */
  public static Optional<String> broken(Throwable ex) {
    for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
      if (cause instanceof PSQLException refused && refused.getServerErrorMessage() != null) {
        return Optional.ofNullable(refused.getServerErrorMessage().getConstraint());
      }
    }
    return Optional.empty();
  }

  /** What it means for the person. Empty: there are no own words for it. */
  public static Optional<String> meaning(Throwable ex) {
    return broken(ex).map(RULES::get);
  }

  private static TransactionSynchronization checkRules(EntityManagerFactory factory) {
    return new TransactionSynchronization() {
      @Override
      public void beforeCommit(boolean readOnly) {
        var entities = EntityManagerFactoryUtils.getTransactionalEntityManager(factory);
        if (!readOnly && entities != null) {
          entities.flush();
          entities.createNativeQuery("set constraints all immediate").executeUpdate();
        }
      }
    };
  }
}
