package com.guilhermedosantoss.nexus.testsupport;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.PlatformOperators.Operator;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Operadores da plataforma que tratam pagamentos ({@code PAY-06}, {@code GOV-39}), como o runbook
 * de tratamento os cria e os usa: cadastrados pelo administrador com o próprio bloco do runbook, e
 * agindo com os blocos do runbook, conectados com o próprio login.
 *
 * <p>Todo ato passa pelo texto do runbook, e não por uma cópia do SQL dele: um bloco que deixou de
 * funcionar falha os testes do que ele faz.
 */
public final class PaymentOperators {

  /** O runbook cujos blocos esta classe executa. */
  public static final OperatorRunbook RUNBOOK =
      new OperatorRunbook("docs/operations/runbooks/payment-treatment.md");

  private PaymentOperators() {}

  /** Um operador do grupo de pagamentos. As respostas são as colunas de cada linha, como texto. */
  public record PaymentOperator(Operator identity) {

    public PaymentOperator {
      Objects.requireNonNull(identity, "identity");
    }

    /** O que espera por uma pessoa, de todas as organizações. */
    public List<String> waiting() throws SQLException {
      return run("waiting", Map.of());
    }

    public List<String> payment(TenantId tenant, PaymentId payment) throws SQLException {
      return run("payment", of(tenant, payment));
    }

    public List<String> history(TenantId tenant, PaymentId payment) throws SQLException {
      return run("history", of(tenant, payment));
    }

    public List<String> treat(TenantId tenant, UUID divergence, String outcome, String reference)
        throws SQLException {
      return run(
          "treat-divergence",
          Map.of(
              "organization_id", tenant.value(),
              "divergence_id", divergence,
              "outcome", outcome,
              "reference", reference));
    }

    /**
     * @param kind {@code REFUND} ou {@code CHARGEBACK}
     */
    public List<String> reverse(TenantId tenant, PaymentId payment, String kind, String reference)
        throws SQLException {
      return run(
          "record-reversal",
          Map.of(
              "organization_id",
              tenant.value(),
              "payment_id",
              payment.value(),
              "kind",
              kind,
              "reference",
              reference));
    }

    public List<String> locate(TenantId tenant, PaymentId payment, String charge, String reference)
        throws SQLException {
      return run(
          "locate-charge",
          Map.of(
              "organization_id",
              tenant.value(),
              "payment_id",
              payment.value(),
              "charge",
              charge,
              "reference",
              reference));
    }

    public List<String> closeUncharged(TenantId tenant, PaymentId payment, String reference)
        throws SQLException {
      return run(
          "close-uncharged",
          Map.of(
              "organization_id", tenant.value(),
              "payment_id", payment.value(),
              "reference", reference));
    }

    /** O provedor continua mostrando como pago o pagamento que tinha contradito. */
    public List<String> dismissContradiction(TenantId tenant, PaymentId payment, String reference)
        throws SQLException {
      return run(
          "dismiss-contradiction",
          Map.of(
              "organization_id", tenant.value(),
              "payment_id", payment.value(),
              "reference", reference));
    }

    /** Uma sessão do operador, para um teste que precisa manter uma transação aberta. */
    public Connection connect() throws SQLException {
      return DriverManager.getConnection(
          PostgresTestDatabase.shared().jdbcUrl(), identity.login(), identity.password());
    }

    private List<String> run(String block, Map<String, Object> variables) throws SQLException {
      return RUNBOOK.queryAs(identity.login(), identity.password(), block, variables);
    }

    private static Map<String, Object> of(TenantId tenant, PaymentId payment) {
      return Map.of("organization_id", tenant.value(), "payment_id", payment.value());
    }
  }

  /** Cadastra um operador novo que só trata pagamentos. */
  public static PaymentOperator register() throws SQLException {
    return new PaymentOperator(PlatformOperators.register(RUNBOOK));
  }

  /** Permite que alguém que já é operador trate pagamentos também, com o mesmo login. */
  public static PaymentOperator authorize(Operator operator) throws SQLException {
    RUNBOOK.query("authorize-operator", Map.of("handle", operator.handle()));
    return new PaymentOperator(operator);
  }
}
