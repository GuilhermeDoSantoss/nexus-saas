package io.github.guilhermedosantoss.architecturefixture.violating.billing.application.usecase;

import org.springframework.jdbc.core.simple.JdbcClient;

/** Violation: a use case holding a JdbcClient. */
public final class JdbcCoupledUseCase {

  private final JdbcClient jdbcClient;

  public JdbcCoupledUseCase(JdbcClient jdbcClient) {
    this.jdbcClient = jdbcClient;
  }

  public JdbcClient jdbcClient() {
    return jdbcClient;
  }
}
