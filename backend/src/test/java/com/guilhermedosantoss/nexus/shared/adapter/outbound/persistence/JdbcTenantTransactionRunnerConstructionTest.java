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
 * O executor tem de recusar uma montagem em que a organização seria definida num pool de conexões e
 * a transação rodaria em outro. Nenhum banco é contatado: a conferência acontece na construção.
 */
class JdbcTenantTransactionRunnerConstructionTest {

  /** Nunca abre uma conexão nestes testes; só serve como identidade de objeto. */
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

  /**
   * Um gerenciador que não expõe recurso nenhum não tem como provar que conexões as transações dele
   * usam.
   */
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
