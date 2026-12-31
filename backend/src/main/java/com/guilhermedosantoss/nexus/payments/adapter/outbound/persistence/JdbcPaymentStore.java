package com.guilhermedosantoss.nexus.payments.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import com.guilhermedosantoss.nexus.payments.domain.payment.PixCode;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.payments.domain.payment.PurchaseTerms;
import com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.AfterCommit;
import com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.LockWaitTimeouts;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.IdempotencyKey;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.RequestFingerprint;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Currency;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link PaymentStore} sobre {@code payments} ({@code PAY-02}), com a role de runtime.
 *
 * <p>Todo comando nomeia a organização e roda sob a política {@code payments_tenant_isolation}. O
 * insert nomeia só o que foi comprado e como, então um pagamento nasce {@code CREATED} na versão 0;
 * o update grava só o que a vida de uma cobrança muda. A versão, a hora da mudança e o histórico de
 * estados são escritos pelos triggers da tabela.
 *
 * <p>Planos, meios, estados e provedores são guardados pelos nomes das suas constantes. Renomear
 * uma constante muda o que é gravado e o que pode ser lido, e exige uma migration das linhas
 * guardadas e da restrição que as lista.
 *
 * <p>É daqui que sai a contagem de como os pagamentos terminam ({@link PaymentOutcomeMeters}): toda
 * mudança de um pagamento feita pela aplicação passa por este {@code update}.
 */
@Component
final class JdbcPaymentStore implements PaymentStore {

  private static final String COLUMNS =
      "tenant_id, id, requested_by, plan_code, period_days, amount_cents, currency, method, status,"
          + " provider, provider_reference, payload_hash, pix_code, expires_at, confirmed_at,"
          + " created_at, updated_at, version";

  // Sem alvo para o conflito: tanto a chave quanto o pagamento aberto podem estar no caminho, e um
  // comando nomeia no máximo um deles. Qualquer outra violação de unicidade é impossível para uma
  // linha que tem um identificador aleatório e ainda não tem referência.
  private static final String INSERT =
      """
      insert into public.payments
        (tenant_id, id, requested_by, plan_code, period_days, amount_cents, currency, method,
         provider, idempotency_key, payload_hash, expires_at)
      values (:tenantId, :id, :requestedBy, :plan, :periodDays, :cents, :currency, :method,
         :provider, :key, :fingerprint, :expiresAt)
      on conflict do nothing
      returning\s\
      """
          + COLUMNS;

  private static final String SELECT = "select " + COLUMNS + " from public.payments";

  private static final String FIND = SELECT + " where tenant_id = :tenantId and id = :id";

  private static final String LOCK = FIND + " for update";

  // E não now(), que é o início da transação (decisão D1).
  private static final String CLOCK = "select clock_timestamp()";

  private static final String FIND_BY_KEY =
      SELECT + " where tenant_id = :tenantId and idempotency_key = :key";

  // Os estados vêm do domínio e são escritos no comando, e não passados como parâmetro: o índice
  // parcial payments_one_open_per_organization só serve a uma condição que o planejador consegue
  // ler.
  private static final String FIND_OPEN =
      SELECT
          + " where tenant_id = :tenantId and status in ("
          + Arrays.stream(PaymentStatus.values())
              .filter(status -> !status.isTerminal())
              .map(status -> "'" + status.name() + "'")
              .collect(Collectors.joining(", "))
          + ")";

  // "before" é a mesma linha, como o comando a encontrou: é o que diz se foi esta mudança que
  // encerrou o pagamento, sem uma consulta a mais. Ela não pode estar desatualizada, porque a
  // versão exigida é a que quem chama leu: se outra transação mudou a linha nesse meio-tempo, a
  // versão não confere e nada é gravado.
  private static final String UPDATE =
      """
      update public.payments
         set status = :status, provider_reference = :reference, expires_at = :expiresAt,
             confirmed_at = :confirmedAt,
             pix_code = case when :finished then null else coalesce(:pixCode, pix_code) end
        from (select status as previous_status
                from public.payments
               where tenant_id = :tenantId and id = :id) before
       where tenant_id = :tenantId and id = :id and version = :version
      returning previous_status,\s\
      """
          + COLUMNS;

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;
  private final PaymentOutcomeMeters outcomes;

  JdbcPaymentStore(JdbcClient jdbc, TenantTransactionGuard guard, PaymentOutcomeMeters outcomes) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
    this.outcomes = Objects.requireNonNull(outcomes, "outcomes");
  }

  @Override
  public Optional<StoredPayment> insert(
      Payment created,
      PaymentProvider provider,
      IdempotencyKey key,
      RequestFingerprint fingerprint) {
    if (created.status() != PaymentStatus.CREATED || created.providerReference().isPresent()) {
      // O insert não nomeia nenhuma das duas colunas, então guardá-lo esqueceria em silêncio o que
      // já se sabe.
      throw new IllegalArgumentException("Only a payment that was just created is inserted");
    }
    guard.requireActive(created.tenantId());
    return waiting(
        jdbc.sql(INSERT)
            .param("tenantId", created.tenantId().value())
            .param("id", created.id().value())
            .param("requestedBy", created.requestedBy().value())
            .param("plan", created.terms().plan().name())
            .param("periodDays", created.terms().periodDays())
            .param("cents", created.terms().price().cents())
            .param("currency", created.terms().price().currency().getCurrencyCode())
            .param("method", created.method().name())
            .param("provider", provider.name())
            .param("key", key.value())
            .param("fingerprint", fingerprint.value())
            .param("expiresAt", utc(created.expiresAt())));
  }

  @Override
  public Optional<StoredPayment> find(TenantId tenantId, PaymentId paymentId) {
    guard.requireActive(tenantId);
    return jdbc.sql(FIND)
        .param("tenantId", tenantId.value())
        .param("id", paymentId.value())
        .query(JdbcPaymentStore::toStored)
        .optional();
  }

  @Override
  public Instant now() {
    return jdbc.sql(CLOCK).query(OffsetDateTime.class).single().toInstant();
  }

  @Override
  public Optional<LockedPayment> lock(TenantId tenantId, PaymentId paymentId) {
    guard.requireActive(tenantId);
    // O relógio é lido em um comando próprio, depois do lock: dentro do comando que bloqueia, ele
    // poderia ser calculado antes da espera.
    return waiting(
            jdbc.sql(LOCK).param("tenantId", tenantId.value()).param("id", paymentId.value()))
        .map(stored -> new LockedPayment(stored, now()));
  }

  @Override
  public Optional<StoredPayment> findByKey(TenantId tenantId, IdempotencyKey key) {
    guard.requireActive(tenantId);
    return jdbc.sql(FIND_BY_KEY)
        .param("tenantId", tenantId.value())
        .param("key", key.value())
        .query(JdbcPaymentStore::toStored)
        .optional();
  }

  @Override
  public Optional<StoredPayment> findOpen(TenantId tenantId) {
    guard.requireActive(tenantId);
    return jdbc.sql(FIND_OPEN)
        .param("tenantId", tenantId.value())
        .query(JdbcPaymentStore::toStored)
        .optional();
  }

  @Override
  public Optional<StoredPayment> update(
      Payment changed, Optional<PixCode> learned, long readVersion) {
    guard.requireActive(changed.tenantId());
    JdbcClient.StatementSpec update =
        jdbc.sql(UPDATE)
            .param("tenantId", changed.tenantId().value())
            .param("id", changed.id().value())
            .param("version", readVersion)
            .param("status", changed.status().name())
            .param(
                "reference", changed.providerReference().map(ProviderReference::value).orElse(null))
            .param("expiresAt", utc(changed.expiresAt()))
            .param("confirmedAt", utc(changed.confirmedAt()))
            .param("finished", changed.status().isTerminal())
            .param("pixCode", learned.map(PixCode::value).orElse(null));
    return waiting(update, JdbcPaymentStore::toUpdated).map(this::counted);
  }

  /** O que uma mudança gravou, e o estado em que ela encontrou o pagamento. */
  private record Updated(PaymentStatus before, StoredPayment stored) {}

  private static Updated toUpdated(ResultSet row, int number) throws SQLException {
    return new Updated(
        PaymentStatus.valueOf(row.getString("previous_status")), toStored(row, number));
  }

  /**
   * Conta o desfecho, se foi esta mudança que o deu, e só depois do commit. Um pagamento já
   * encerrado ainda pode mudar, quando a cobrança dele fica conhecida, e isso não é outro desfecho.
   */
  private StoredPayment counted(Updated updated) {
    StoredPayment stored = updated.stored();
    Payment payment = stored.payment();
    if (!updated.before().isTerminal() && payment.status().isTerminal()) {
      Duration untilTheOutcome = Duration.between(stored.createdAt(), stored.updatedAt());
      AfterCommit.run(() -> outcomes.record(payment.method(), payment.status(), untilTheOutcome));
    }
    return stored;
  }

  /**
   * O lock e as duas escritas podem esperar por outra transação do mesmo pagamento ou da mesma
   * organização. O repositório não limita a espera, mas quem já a limitou, bloqueando antes o
   * contador de uso (ADR-006), precisa ver aqui a mesma falha transitória dos outros módulos.
   */
  private static Optional<StoredPayment> waiting(JdbcClient.StatementSpec statement) {
    return waiting(statement, JdbcPaymentStore::toStored);
  }

  private static <T> Optional<T> waiting(JdbcClient.StatementSpec statement, RowMapper<T> mapper) {
    try {
      return statement.query(mapper).optional();
    } catch (DataAccessException failure) {
      throw LockWaitTimeouts.asTransient(failure, "A payment of the organization");
    }
  }

  /**
   * As colunas já passaram pelas restrições da tabela, que repetem as invariantes do aggregate. Os
   * construtores as conferem de novo, para que uma linha que já não serve (uma constante renomeada,
   * uma restrição removida) falhe aqui, em vez de ser lida como outra coisa.
   */
  private static StoredPayment toStored(ResultSet row, int number) throws SQLException {
    Payment payment =
        Payment.stored(
            new TenantId(row.getObject("tenant_id", UUID.class)),
            new PaymentId(row.getObject("id", UUID.class)),
            new IdentityId(row.getObject("requested_by", UUID.class)),
            new PurchaseTerms(
                PaidPlan.valueOf(row.getString("plan_code")),
                new Money(
                    row.getLong("amount_cents"), Currency.getInstance(row.getString("currency"))),
                row.getInt("period_days")),
            PaymentMethod.valueOf(row.getString("method")),
            PaymentStatus.valueOf(row.getString("status")),
            instant(row, "expires_at"),
            Optional.ofNullable(row.getString("provider_reference")).map(ProviderReference::new),
            instant(row, "confirmed_at"));
    return new StoredPayment(
        payment,
        PaymentProvider.valueOf(row.getString("provider")),
        new RequestFingerprint(row.getString("payload_hash")),
        Optional.ofNullable(row.getString("pix_code")).map(PixCode::new),
        row.getLong("version"),
        instant(row, "created_at").orElseThrow(),
        instant(row, "updated_at").orElseThrow());
  }

  private static Optional<Instant> instant(ResultSet row, String column) throws SQLException {
    return Optional.ofNullable(row.getObject(column, OffsetDateTime.class))
        .map(OffsetDateTime::toInstant);
  }

  private static OffsetDateTime utc(Optional<Instant> instant) {
    return instant.map(value -> value.atOffset(ZoneOffset.UTC)).orElse(null);
  }
}
