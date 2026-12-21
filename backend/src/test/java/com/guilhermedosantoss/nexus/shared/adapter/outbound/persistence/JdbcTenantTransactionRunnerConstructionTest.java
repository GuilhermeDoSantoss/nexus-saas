package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;

/**
 * The runner must refuse a wiring in which the tenant would be bound on one connection pool while
 * the transaction runs on another. No database is contacted: the check happens at construction.
 */
class JdbcTenantTransactionRunnerConstructionTest {

  /** Never opens a connection in these tests; it only provides object identity. */
  private static DataSource unusedDataSource() {
    return new DriverManagerDataSource("jdbc:postgresql://unused.invalid/unused");
  }

  @Test
  void acceptsTheTransactionManagerOfItsOwnDataSource() {
    DataSource dataSource = unusedDataSource();

    assertThatCode(() ->
            new JdbcTenantTransactionRunner(new JdbcTransactionManager(dataSource), dataSource))
        .doesNotThrowAnyException();
  }

  @Test
  void rejectsATransactionManagerOfAnotherDataSource() {
    DataSource transactional = unusedDataSource();
    DataSource other = unusedDataSource();

    assertThatIllegalStateException()
        .isThrownBy(
            () -> new JdbcTenantTransactionRunner(new JdbcTransactionManager(transactional), other))
        .withMessageContaining("its own DataSource");
  }

  /** A manager that exposes no resource cannot prove which connections its transactions use. */
  @Test
  void rejectsATransactionManagerThatDoesNotExposeItsDataSource() {
    PlatformTransactionManager opaque =
        new PlatformTransactionManager() {
          @Override
          public TransactionStatus getTransaction(TransactionDefinition definition) {
            throw new UnsupportedOperationException();
          }

          @Override
          public void commit(TransactionStatus status) {
            throw new UnsupportedOperationException();
          }

          @Override
          public void rollback(TransactionStatus status) {
            throw new UnsupportedOperationException();
          }
        };

    assertThatIllegalStateException()
        .isThrownBy(() -> new JdbcTenantTransactionRunner(opaque, unusedDataSource()));
  }

  @Test
  void requiresBothCollaborators() {
    DataSource dataSource = unusedDataSource();

    assertThatNullPointerException()
        .isThrownBy(() -> new JdbcTenantTransactionRunner(null, dataSource));
    assertThatNullPointerException()
        .isThrownBy(
            () -> new JdbcTenantTransactionRunner(new JdbcTransactionManager(dataSource), null));
  }
}
