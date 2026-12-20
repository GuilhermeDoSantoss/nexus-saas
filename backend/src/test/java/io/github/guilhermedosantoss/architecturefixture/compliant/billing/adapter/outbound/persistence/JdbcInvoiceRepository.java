package io.github.guilhermedosantoss.architecturefixture.compliant.billing.adapter.outbound.persistence;

import io.github.guilhermedosantoss.architecturefixture.compliant.billing.application.port.InvoiceRepository;
import io.github.guilhermedosantoss.architecturefixture.compliant.billing.domain.Invoice;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Persistence adapter: the only place allowed to hold a JdbcClient. */
public final class JdbcInvoiceRepository implements InvoiceRepository {

  private final JdbcClient jdbcClient;

  public JdbcInvoiceRepository(JdbcClient jdbcClient) {
    this.jdbcClient = jdbcClient;
  }

  @Override
  public void save(Invoice invoice) {
    jdbcClient
        .sql("insert into invoices (number, issued_at) values (:number, :issuedAt)")
        .param("number", invoice.number())
        .param("issuedAt", invoice.issuedAt())
        .update();
  }
}
