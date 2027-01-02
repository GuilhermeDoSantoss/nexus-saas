package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.organizations.application.dto.RegisterIdentityInput;
import com.guilhermedosantoss.nexus.organizations.application.dto.RegisteredIdentity;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.usecase.RegisterIdentityUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.UntrustedIdentityIssuerException;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * O registro de identidade de ponta a ponta: o caso de uso como a aplicação o monta, o registro em
 * JDBC, a role de runtime e um PostgreSQL real ({@code IAM-04}).
 *
 * <p>O invariante em teste: uma identidade interna por (emissor, subject), sejam quais forem a
 * ordem, a concorrência ou o resultado das chamadas que a registram, com exatamente uma delas
 * informada de que foi o primeiro acesso. As linhas são contadas pelo superusuário do contêiner,
 * porque a role de runtime, de propósito, não pode ler a tabela: é essa a ideia do desenho, e
 * também o motivo de um teste que perguntasse à role de runtime não provar nada.
 *
 * <p>Os subjects são aleatórios por teste, então testes que compartilham o banco nunca veem as
 * linhas uns dos outros.
 */
@IntegrationTest
class IdentityRegistrationIntegrationTest {

  /** O emissor em que a aplicação confia nos testes (o mesmo que assina os tokens de teste). */
  private static final String ISSUER = TestIdentityProvider.ISSUER;

  private static final String OTHER_ISSUER = "https://other-identity.test.invalid/realms/nexus";

  @Autowired private RegisterIdentityUseCase registerIdentity;
  @Autowired private IdentityRegistry registry;
  @Autowired private TenantTransactionRunner tenantTransactions;

  @Test
  void theFirstAccessCreatesTheIdentityAndEveryLaterOneReturnsIt() throws SQLException {
    String subject = newSubject();

    RegisteredIdentity first = register(subject);
    RegisteredIdentity second = register(subject);
    RegisteredIdentity third = register(subject);

    assertThat(first.firstAccess()).isTrue();
    assertThat(second.firstAccess()).isFalse();
    assertThat(third.firstAccess()).isFalse();
    assertThat(second.identityId()).isEqualTo(first.identityId());
    assertThat(third.identityId()).isEqualTo(first.identityId());
    assertThat(rowsFor(ISSUER, subject)).isEqualTo(1);
  }

  @Test
  void differentSubjectsOfTheSameIssuerAreDifferentIdentities() throws SQLException {
    RegisteredIdentity one = register(newSubject());
    RegisteredIdentity other = register(newSubject());

    assertThat(one.identityId()).isNotEqualTo(other.identityId());
    assertThat(one.firstAccess()).isTrue();
    assertThat(other.firstAccess()).isTrue();
  }

  /**
   * O subject só é único dentro do emissor dele. Registrado diretamente no registro, porque o caso
   * de uso confia num emissor só nos testes: esta é a regra do armazenamento, e não a política de
   * emissores.
   */
  @Test
  void theSameSubjectUnderTwoIssuersIsTwoIdentities() throws SQLException {
    String subject = newSubject();

    RegisteredIdentity atTrusted = registry.register(new ExternalIdentity(ISSUER, subject));
    RegisteredIdentity atOther = registry.register(new ExternalIdentity(OTHER_ISSUER, subject));

    assertThat(atTrusted.identityId()).isNotEqualTo(atOther.identityId());
    assertThat(atTrusted.firstAccess()).isTrue();
    assertThat(atOther.firstAccess()).isTrue();
    assertThat(rowsFor(ISSUER, subject)).isEqualTo(1);
    assertThat(rowsFor(OTHER_ISSUER, subject)).isEqualTo(1);
  }

  /** Os subjects são comparados exatamente: maiúsculas diferentes são outra pessoa. */
  @Test
  void subjectsDifferingOnlyInCaseAreDifferentIdentities() {
    String subject = newSubject();

    RegisteredIdentity lower = register(subject.toLowerCase());
    RegisteredIdentity upper = register(subject.toUpperCase());

    assertThat(lower.identityId()).isNotEqualTo(upper.identityId());
  }

  @Test
  void anUntrustedIssuerRegistersNothing() throws SQLException {
    String subject = newSubject();

    assertThatThrownBy(
            () -> registerIdentity.execute(new RegisterIdentityInput(OTHER_ISSUER, subject)))
        .isInstanceOf(UntrustedIdentityIssuerException.class);
    assertThat(rowsFor(OTHER_ISSUER, subject)).isZero();
  }

  /**
   * Muitos primeiros acessos da mesma pessoa no mesmo momento (várias abas, um login repetido): uma
   * linha, um identificador para todos, exatamente um primeiro acesso.
   */
  @Test
  void concurrentFirstAccessesOfTheSamePrincipalCreateOneIdentity() throws Exception {
    String subject = newSubject();
    List<RegisteredIdentity> results = concurrently(16, index -> register(subject));

    assertThat(results.stream().map(RegisteredIdentity::identityId).collect(Collectors.toSet()))
        .hasSize(1);
    assertThat(results.stream().filter(RegisteredIdentity::firstAccess).count()).isEqualTo(1);
    assertThat(rowsFor(ISSUER, subject)).isEqualTo(1);
  }

  @Test
  void concurrentFirstAccessesOfDifferentPrincipalsCreateOneIdentityEach() throws Exception {
    List<String> subjects = new ArrayList<>();
    for (int index = 0; index < 16; index++) {
      subjects.add(newSubject());
    }
    List<RegisteredIdentity> results = concurrently(16, index -> register(subjects.get(index)));

    Set<IdentityId> identifiers =
        results.stream().map(RegisteredIdentity::identityId).collect(Collectors.toSet());
    assertThat(identifiers).hasSize(16);
    assertThat(results).allMatch(RegisteredIdentity::firstAccess);
  }

  /**
   * Outra sessão está criando a mesma identidade e ainda não confirmou. O registro espera no índice
   * único; quando aquela sessão confirma, ele recebe o identificador dela e não é o primeiro
   * acesso.
   */
  @Test
  void aRegistrationWaitsForAnInFlightOneAndAdoptsItsIdentityWhenItCommits() throws Exception {
    String subject = newSubject();
    UUID inFlight = UUID.randomUUID();
    try (Connection other = runtimeConnection()) {
      other.setAutoCommit(false);
      insertIdentity(other, inFlight, subject);

      ExecutorService executor = Executors.newSingleThreadExecutor();
      try {
        Future<RegisteredIdentity> waiting = executor.submit(() -> register(subject));
        awaitBlockedOnTheUniqueIndex();
        assertThat(waiting).isNotDone();

        other.commit();

        RegisteredIdentity result = waiting.get(10, TimeUnit.SECONDS);
        assertThat(result.identityId().value()).isEqualTo(inFlight);
        assertThat(result.firstAccess()).isFalse();
      } finally {
        executor.shutdownNow();
      }
    }
    assertThat(rowsFor(ISSUER, subject)).isEqualTo(1);
  }

  /** A mesma situação, mas a outra sessão desfaz: o registro que esperava cria a linha. */
  @Test
  void aRegistrationWaitsForAnInFlightOneAndCreatesTheIdentityWhenItRollsBack() throws Exception {
    String subject = newSubject();
    UUID inFlight = UUID.randomUUID();
    try (Connection other = runtimeConnection()) {
      other.setAutoCommit(false);
      insertIdentity(other, inFlight, subject);

      ExecutorService executor = Executors.newSingleThreadExecutor();
      try {
        Future<RegisteredIdentity> waiting = executor.submit(() -> register(subject));
        awaitBlockedOnTheUniqueIndex();

        other.rollback();

        RegisteredIdentity result = waiting.get(10, TimeUnit.SECONDS);
        assertThat(result.identityId().value()).isNotEqualTo(inFlight);
        assertThat(result.firstAccess()).isTrue();
      } finally {
        executor.shutdownNow();
      }
    }
    assertThat(rowsFor(ISSUER, subject)).isEqualTo(1);
  }

  /**
   * Dentro de uma unidade de trabalho maior, o registro é confirmado ou desfeito com ela: uma
   * criação que falha depois de registrar não deixa identidade nenhuma, e o próximo acesso é de
   * novo o primeiro.
   */
  @Test
  void aRegistrationRolledBackWithItsTransactionLeavesNoIdentity() throws SQLException {
    String subject = newSubject();
    TenantContext context =
        new TenantContext(new TenantId(UUID.randomUUID()), new IdentityId(UUID.randomUUID()));
    RuntimeException failure = new IllegalStateException("the larger unit of work fails");

    Throwable thrown =
        catchThrowable(() ->
            tenantTransactions.run(
                context,
                () -> {
                  assertThat(register(subject).firstAccess()).isTrue();
                  throw failure;
                }));

    assertThat(thrown).isSameAs(failure);
    assertThat(rowsFor(ISSUER, subject)).isZero();
    assertThat(register(subject).firstAccess()).isTrue();
    assertThat(rowsFor(ISSUER, subject)).isEqualTo(1);
  }

  private RegisteredIdentity register(String subject) {
    return registerIdentity.execute(new RegisterIdentityInput(ISSUER, subject));
  }

  private interface Registration {
    RegisteredIdentity run(int index) throws Exception;
  }

  /** Roda os registros em outras tantas threads, liberadas juntas. */
  private static List<RegisteredIdentity> concurrently(int threads, Registration registration)
      throws Exception {
    CyclicBarrier start = new CyclicBarrier(threads);
    ExecutorService executor = Executors.newFixedThreadPool(threads);
    try {
      List<Future<RegisteredIdentity>> futures = new ArrayList<>();
      for (int index = 0; index < threads; index++) {
        int current = index;
        futures.add(
            executor.submit(() -> {
              start.await(10, TimeUnit.SECONDS);
              return registration.run(current);
            }));
      }
      List<RegisteredIdentity> results = new ArrayList<>();
      for (Future<RegisteredIdentity> future : futures) {
        results.add(future.get(30, TimeUnit.SECONDS));
      }
      return results;
    } finally {
      executor.shutdownNow();
    }
  }

  /**
   * Espera até uma sessão do banco ficar bloqueada num lock ao inserir em {@code identities}: a
   * prova de que o registro está esperando a outra transação, em vez de passar na frente dela. Lido
   * pelo superusuário, que vê todas as sessões.
   */
  private static void awaitBlockedOnTheUniqueIndex() throws Exception {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                """
                select count(*) from pg_stat_activity
                 where wait_event_type = 'Lock' and query like '%insert into public.identities%'
                """)) {
      while (System.nanoTime() < deadline) {
        try (ResultSet row = statement.executeQuery()) {
          row.next();
          if (row.getLong(1) > 0) {
            return;
          }
        }
        Thread.sleep(20);
      }
    }
    throw new AssertionError("The registration never waited for the in-flight insert");
  }

  /** A própria role de runtime, como seria outra instância da aplicação. */
  private static Connection runtimeConnection() throws SQLException {
    return DriverManager.getConnection(
        PostgresTestDatabase.shared().jdbcUrl(),
        PostgresTestDatabase.RUNTIME_ROLE,
        PostgresTestDatabase.shared().runtimePassword());
  }

  private static void insertIdentity(Connection connection, UUID id, String subject)
      throws SQLException {
    try (PreparedStatement insert =
        connection.prepareStatement(
            "insert into public.identities (id, issuer, subject) values (?, ?, ?)")) {
      insert.setObject(1, id);
      insert.setString(2, ISSUER);
      insert.setString(3, subject);
      insert.executeUpdate();
    }
  }

  private static long rowsFor(String issuer, String subject) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "select count(*) from public.identities where issuer = ? and subject = ?")) {
      statement.setString(1, issuer);
      statement.setString(2, subject);
      try (ResultSet row = statement.executeQuery()) {
        row.next();
        return row.getLong(1);
      }
    }
  }

  private static String newSubject() {
    return "subject-" + UUID.randomUUID();
  }
}
