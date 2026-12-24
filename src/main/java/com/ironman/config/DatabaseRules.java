package com.ironman.config;

import jakarta.persistence.EntityManagerFactory;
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
