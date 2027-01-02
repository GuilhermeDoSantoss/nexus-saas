package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationSlugUnavailableException;
import com.guilhermedosantoss.nexus.organizations.domain.organization.Organization;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationName;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationSlug;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;

/**
 * O repositório de organizações como a aplicação o monta, num PostgreSQL real, como a role de
 * runtime ({@code ORG-01}).
 *
 * <p>Cobre: a ida e a volta que mantêm todo valor, o estado que o banco atribui, a unicidade global
 * do slug decidida pela constraint (também sob concorrência, sem esperas fixas), a diferença entre
 * um slug ocupado e qualquer outra falha de integridade, a recusa de rodar fora da transação de
 * tenant da organização nomeada, e o mapeamento de um estado suspenso gravado.
 *
 * <p>Slugs e identificadores são aleatórios por teste, então testes que compartilham o banco nunca
 * colidem. As linhas são conferidas e preparadas pelo superusuário do contêiner, que o Row-Level
 * Security não filtra.
 */
@IntegrationTest
class OrganizationRepositoryIntegrationTest {

  @Autowired private OrganizationRepository organizations;
  @Autowired private TenantTransactionRunner transactions;

  @Test
  void anOrganizationIsStoredAndReadBackWithEveryValue() {
    Organization created = newOrganization("Agência Lume Digital Ltda.", newSlug());

    transactions.run(contextOf(created), () -> organizations.add(created));
    Optional<Organization> read =
        transactions.read(contextOf(created), () -> organizations.findById(created.id()));

    assertThat(read).isPresent();
    Organization stored = read.orElseThrow();
    assertThat(stored.id()).isEqualTo(created.id());
    assertThat(stored.name()).isEqualTo(created.name());
    assertThat(stored.slug()).isEqualTo(created.slug());
    assertThat(stored.status()).isEqualTo(OrganizationStatus.ACTIVE);
    assertThat(stored.version()).isZero();
  }

  @Test
  void anUnknownOrganizationIsEmptyInsideItsOwnTransaction() {
    TenantId unknown = new TenantId(UUID.randomUUID());

    assertThat(transactions.read(contextOf(unknown), () -> organizations.findById(unknown)))
        .isEmpty();
  }

  @Test
  void aSlugHeldByAnotherOrganizationIsUnavailable() throws SQLException {
    String slug = newSlug();
    Organization first = newOrganization("First", slug);
    Organization second = newOrganization("Second", slug);
    transactions.run(contextOf(first), () -> organizations.add(first));

    Throwable failure =
        catchThrowable(() -> transactions.run(contextOf(second), () -> organizations.add(second)));

    assertThat(failure)
        .isInstanceOfSatisfying(
            OrganizationSlugUnavailableException.class,
            taken -> {
              assertThat(taken.category()).isEqualTo(ErrorCategory.CONFLICT);
              assertThat(taken.code().value()).isEqualTo("organization.slug_unavailable");
              assertThat(taken.detail()).doesNotContain(slug);
            });
    assertThat(rowsWithSlug(slug)).isEqualTo(1);
    assertThat(rowExists(second.id())).isFalse();
  }

  /**
   * Entradas que só diferem em maiúsculas ou espaços em volta são o mesmo slug depois de
   * normalizadas.
   */
  @Test
  void slugUniquenessHoldsForEverySpellingOfTheSameSlug() {
    String slug = newSlug();
    Organization first = newOrganization("First", slug);
    transactions.run(contextOf(first), () -> organizations.add(first));
    Organization shouted =
        Organization.create(
            new TenantId(UUID.randomUUID()),
            OrganizationName.of("Shouted"),
            OrganizationSlug.of("  " + slug.toUpperCase(Locale.ROOT) + " "));

    assertThatThrownBy(() -> transactions.run(contextOf(shouted), () -> organizations.add(shouted)))
        .isInstanceOf(OrganizationSlugUnavailableException.class);
  }

  /**
   * Só a constraint do slug significa "ocupado". Uma segunda linha com o mesmo identificador (uma
   * colisão de chave primária) é um defeito de integridade e não pode ser disfarçada de conflito de
   * slug.
   */
  @Test
  void anyOtherUniqueViolationIsNotReportedAsATakenSlug() {
    Organization first = newOrganization("First", newSlug());
    transactions.run(contextOf(first), () -> organizations.add(first));
    Organization sameId =
        Organization.create(
            first.id(), OrganizationName.of("Same id"), OrganizationSlug.of(newSlug()));

    Throwable failure =
        catchThrowable(() -> transactions.run(contextOf(sameId), () -> organizations.add(sameId)));

    assertThat(failure)
        .isInstanceOf(DuplicateKeyException.class)
        .isNotInstanceOf(OrganizationSlugUnavailableException.class);
  }

  /**
   * Quatro criações do mesmo slug (uma por conexão do pool de teste) são liberadas juntas por uma
   * barreira, cada uma na própria transação de tenant. Exatamente uma vence; a toda outra se diz
   * que o slug está ocupado; existe uma linha.
   */
  @Test
  void concurrentCreationsOfTheSameSlugEndWithExactlyOneOrganization() throws Exception {
    String slug = newSlug();
    int contenders = 4;
    CyclicBarrier start = new CyclicBarrier(contenders);
    ExecutorService workers = Executors.newFixedThreadPool(contenders);
    List<Future<Throwable>> outcomes = new ArrayList<>();
    try {
      for (int index = 0; index < contenders; index++) {
        Organization contender = newOrganization("Contender " + index, slug);
        outcomes.add(
            workers.submit(() -> {
              start.await(10, TimeUnit.SECONDS);
              return catchThrowable(
                  () -> transactions.run(contextOf(contender), () -> organizations.add(contender)));
            }));
      }
      int succeeded = 0;
      int taken = 0;
      for (Future<Throwable> outcome : outcomes) {
        Throwable failure = outcome.get(60, TimeUnit.SECONDS);
        if (failure == null) {
          succeeded++;
        } else {
          assertThat(failure).isInstanceOf(OrganizationSlugUnavailableException.class);
          taken++;
        }
      }
      assertThat(succeeded).isEqualTo(1);
      assertThat(taken).isEqualTo(contenders - 1);
      assertThat(rowsWithSlug(slug)).isEqualTo(1);
    } finally {
      workers.shutdownNow();
    }
  }

  /** Slugs diferentes nunca disputam: toda criação concorrente dá certo. */
  @Test
  void concurrentCreationsOfDifferentSlugsAllSucceed() throws Exception {
    int organizationsToCreate = 4;
    CyclicBarrier start = new CyclicBarrier(organizationsToCreate);
    ExecutorService workers = Executors.newFixedThreadPool(organizationsToCreate);
    List<Organization> created = new ArrayList<>();
    List<Future<Throwable>> outcomes = new ArrayList<>();
    try {
      for (int index = 0; index < organizationsToCreate; index++) {
        Organization organization = newOrganization("Parallel " + index, newSlug());
        created.add(organization);
        outcomes.add(
            workers.submit(() -> {
              start.await(10, TimeUnit.SECONDS);
              return catchThrowable(() ->
                  transactions.run(contextOf(organization), () -> organizations.add(organization)));
            }));
      }
      for (Future<Throwable> outcome : outcomes) {
        assertThat(outcome.get(60, TimeUnit.SECONDS)).isNull();
      }
      for (Organization organization : created) {
        assertThat(rowExists(organization.id())).isTrue();
      }
    } finally {
      workers.shutdownNow();
    }
  }

  @Test
  void theRepositoryRefusesToRunOutsideTheTransactionOfTheOrganizationNamed() {
    Organization organization = newOrganization("Outside", newSlug());
    TenantContext otherTenant = contextOf(new TenantId(UUID.randomUUID()));

    assertThatThrownBy(() -> organizations.add(organization))
        .isInstanceOf(TenantTransactionViolationException.class);
    assertThatThrownBy(() -> transactions.run(otherTenant, () -> organizations.add(organization)))
        .isInstanceOf(TenantTransactionViolationException.class);
    assertThatThrownBy(() -> organizations.findById(organization.id()))
        .isInstanceOf(TenantTransactionViolationException.class);
    assertThatThrownBy(
            () -> transactions.read(otherTenant, () -> organizations.findById(organization.id())))
        .isInstanceOf(TenantTransactionViolationException.class);
  }

  /**
   * Acrescentar serve só para uma organização nova: uma já suspensa ou já gravada, com a versão
   * avançada, é recusada.
   */
  @Test
  void onlyANewOrganizationCanBeAdded() {
    Organization suspended = newOrganization("Suspended", newSlug());
    suspended.suspend();
    Organization stored =
        Organization.restore(
            new TenantId(UUID.randomUUID()),
            OrganizationName.of("Stored"),
            OrganizationSlug.of(newSlug()),
            OrganizationStatus.ACTIVE,
            3);

    assertThatThrownBy(
            () -> transactions.run(contextOf(suspended), () -> organizations.add(suspended)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> transactions.run(contextOf(stored), () -> organizations.add(stored)))
        .isInstanceOf(IllegalArgumentException.class);
  }

  /** Uma organização suspensa, gravada pelo superusuário, é lida de volta como suspensa. */
  @Test
  void aStoredSuspendedOrganizationIsReadAsSuspended() throws SQLException {
    Organization organization = newOrganization("To suspend", newSlug());
    transactions.run(contextOf(organization), () -> organizations.add(organization));
    asSuperuser(
        "update public.tenants set status = 'SUSPENDED', suspended_at = now(),"
            + " suspension_reason = 'TERMS_VIOLATION', version = 1 where id = ?",
        organization.id().value());

    Organization read =
        transactions
            .read(contextOf(organization), () -> organizations.findById(organization.id()))
            .orElseThrow();

    assertThat(read.status()).isEqualTo(OrganizationStatus.SUSPENDED);
    assertThat(read.version()).isEqualTo(1);
  }

  private static Organization newOrganization(String name, String slug) {
    return Organization.create(
        new TenantId(UUID.randomUUID()), OrganizationName.of(name), OrganizationSlug.of(slug));
  }

  private static TenantContext contextOf(Organization organization) {
    return contextOf(organization.id());
  }

  /** Quem cria uma organização é uma identidade; qualquer uma serve para testes de persistência. */
  private static TenantContext contextOf(TenantId tenantId) {
    return new TenantContext(tenantId, new IdentityId(UUID.randomUUID()));
  }

  private static String newSlug() {
    return "org-" + UUID.randomUUID().toString().substring(0, 13);
  }

  private static int rowsWithSlug(String slug) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement("select count(*) from public.tenants where slug = ?")) {
      statement.setString(1, slug);
      try (ResultSet row = statement.executeQuery()) {
        row.next();
        return row.getInt(1);
      }
    }
  }

  private static boolean rowExists(TenantId id) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement("select 1 from public.tenants where id = ?")) {
      statement.setObject(1, id.value());
      try (ResultSet row = statement.executeQuery()) {
        return row.next();
      }
    }
  }

  private static void asSuperuser(String sql, Object parameter) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      statement.setObject(1, parameter);
      statement.executeUpdate();
    }
  }
}
