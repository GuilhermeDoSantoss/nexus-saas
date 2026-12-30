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
 * Platform operators who treat payments ({@code PAY-06}, {@code GOV-39}) as the treatment runbook
 * creates and uses them: registered by the administrator with the runbook's own block, and acting
 * with the runbook's blocks connected with their own login.
 *
 * <p>Every act goes through the text of the runbook and not through a copy of its SQL, so a block
 * that stopped working fails the tests of what it does.
 */
public final class PaymentOperators {

  /** The runbook whose blocks this class runs. */
  public static final OperatorRunbook RUNBOOK =
      new OperatorRunbook("docs/operations/runbooks/payment-treatment.md");

  private PaymentOperators() {}

  /** An operator of the payments group. The answers are the columns of each row, as text. */
  public record PaymentOperator(Operator identity) {

    public PaymentOperator {
      Objects.requireNonNull(identity, "identity");
    }

    /** What waits for a person, of every organization. */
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
     * @param kind {@code REFUND} or {@code CHARGEBACK}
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

    /** A session of the operator, for a test that has to hold a transaction open. */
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

  /** Registers a new operator who only treats payments. */
  public static PaymentOperator register() throws SQLException {
    return new PaymentOperator(PlatformOperators.register(RUNBOOK));
  }

  /** Lets somebody who is already an operator treat payments too, with the same login. */
  public static PaymentOperator authorize(Operator operator) throws SQLException {
    RUNBOOK.query("authorize-operator", Map.of("handle", operator.handle()));
    return new PaymentOperator(operator);
  }
}
