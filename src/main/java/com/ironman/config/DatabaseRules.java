package com.ironman.config;

import jakarta.persistence.EntityManagerFactory;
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
