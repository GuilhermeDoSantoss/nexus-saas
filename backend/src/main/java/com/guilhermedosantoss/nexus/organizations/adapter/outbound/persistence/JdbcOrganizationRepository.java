package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationSlugUnavailableException;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationStatusLock;
import com.guilhermedosantoss.nexus.organizations.domain.organization.Organization;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationName;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationSlug;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationStatus;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * O {@link OrganizationRepository} sobre a tabela {@code tenants} do PostgreSQL, com a role de
 * runtime ({@code ORG-01}).
 *
 * <p><b>Isolamento.</b> A tabela é a raiz das organizações: a política de Row-Level Security dela
 * compara o {@code id} da linha com a organização ligada à transação. Cada método pede antes ao
 * {@link TenantTransactionGuard} que confirme que a transação é da organização nomeada, então uma
 * chamada fora do {@code TenantTransactionRunner} falha às claras, em vez de não devolver nada. A
 * política continua sendo o que protege os dados se essa conferência um dia fosse pulada.
 *
 * <p><b>Privilégios.</b> A role de runtime só tem SELECT, INSERT em {@code (id, slug, name)} e
 * UPDATE em {@code (name, version)} ({@code ORG-03}). Situação, versão e data de criação começam
 * dos valores padrão das colunas, então uma organização nova está ativa na versão 0, envie esta
 * classe o que enviar; depois disso, a aplicação nunca grava o slug, a situação ou a data de
 * criação. A situação só muda pela rotina de ciclo de vida {@code change_organization_status}
 * (ORG-04), executada por um operador da plataforma, nunca por esta role. Não há concessão de
 * DELETE.
 *
 * <p><b>Concorrência otimista.</b> {@link #rename} compara a versão e grava num comando só e
 * devolve a nova versão, então, de duas mudanças feitas a partir da mesma versão, exatamente uma
 * grava; a outra não encontra linha e não grava nada.
 *
 * <p><b>Erros.</b> Só uma violação de unicidade de {@code tenants_slug_key}, identificada pelo nome
 * da constraint que o servidor informa, significa "slug em uso". Qualquer outra falha (uma colisão
 * de chave primária, uma CHECK que discorda do domínio, uma política que recusa a linha, uma
 * conexão perdida) é um defeito ou uma indisponibilidade e segue sem mudança, para ser respondida
 * como tal pelo tratamento de erros. Tratar todo erro de integridade como slug repetido esconderia
 * defeitos reais atrás de uma mensagem plausível.
 *
 * <p>As situações são gravadas com os nomes do Blueprint ({@code ACTIVE}, {@code SUSPENDED}) e
 * mapeadas explicitamente, para a renomeação de uma constante do enum nunca mudar o que é gravado
 * ou lido.
 */
@Component
final class JdbcOrganizationRepository implements OrganizationRepository, OrganizationStatusLock {

  /** Nome da constraint de unicidade do slug, como declarada no changeset. */
  static final String SLUG_CONSTRAINT = "tenants_slug_key";

  private static final String INSERT =
      """
      insert into public.tenants (id, slug, name)
      values (:id, :slug, :name)
      """;

  // A conferência da versão e a gravação são um comando só; o RETURNING dá a versão que esta
  // gravação produziu. Nenhuma linha significa que a versão gravada mudou (ou que a organização não
  // está ativa): quem chama comunica uma precondição que falhou, e nada foi alterado.
  private static final String RENAME =
      """
      update public.tenants
         set name = :name, version = version + 1
       where id = :id
         and version = :expectedVersion
         and status = 'ACTIVE'
      returning version
      """;

  private static final String FIND_BY_ID =
      """
      select id, slug, name, status, version
        from public.tenants
       where id = :id
      """;

  // FOR SHARE: uma suspensão simultânea (um UPDATE desta linha) espera terminar a transação que leu
  // a organização como ativa; leituras simultâneas não se impedem.
  private static final String LOCK_STATUS =
      """
      select status
        from public.tenants
       where id = :id
         for share
      """;

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcOrganizationRepository(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = jdbc;
    this.guard = guard;
  }

  @Override
  public void add(Organization organization) {
    if (organization.version() != 0 || organization.status() != OrganizationStatus.ACTIVE) {
      throw new IllegalArgumentException("Only a new organization can be added");
    }
    guard.requireActive(organization.id());
    try {
      jdbc.sql(INSERT)
          .param("id", organization.id().value())
          .param("slug", organization.slug().value())
          .param("name", organization.name().value())
          .update();
    } catch (DuplicateKeyException duplicate) {
      if (SLUG_CONSTRAINT.equals(violatedConstraint(duplicate))) {
        throw new OrganizationSlugUnavailableException(duplicate);
      }
      throw duplicate;
    }
  }

  @Override
  public OptionalLong rename(TenantId id, OrganizationName name, long expectedVersion) {
    guard.requireActive(id);
    List<Long> versions =
        jdbc.sql(RENAME)
            .param("id", id.value())
            .param("name", name.value())
            .param("expectedVersion", expectedVersion)
            .query(Long.class)
            .list();
    return versions.isEmpty() ? OptionalLong.empty() : OptionalLong.of(versions.getFirst());
  }

  @Override
  public Optional<OrganizationStatus> lockStatus(TenantId tenantId) {
    guard.requireActive(tenantId);
    return jdbc.sql(LOCK_STATUS)
        .param("id", tenantId.value())
        .query(String.class)
        .optional()
        .map(OrganizationStatus::valueOf);
  }

  @Override
  public Optional<Organization> findById(TenantId id) {
    guard.requireActive(id);
    return jdbc.sql(FIND_BY_ID).param("id", id.value()).query(this::toOrganization).optional();
  }

  private Organization toOrganization(ResultSet row, int rowNumber) throws SQLException {
    return Organization.restore(
        new TenantId(row.getObject("id", UUID.class)),
        new OrganizationName(row.getString("name")),
        new OrganizationSlug(row.getString("slug")),
        status(row.getString("status")),
        row.getLong("version"));
  }

  private static OrganizationStatus status(String stored) {
    return switch (stored) {
      case "ACTIVE" -> OrganizationStatus.ACTIVE;
      case "SUSPENDED" -> OrganizationStatus.SUSPENDED;
      // Inalcançável enquanto a constraint tenants_status_valid valer; falhar é a resposta segura.
      default -> throw new IllegalStateException("Unknown organization status in the store");
    };
  }

  /**
   * A constraint que o servidor nomeia no erro, ou null. É lida da própria mensagem do servidor
   * (campo {@code n}), nunca extraída do texto traduzido.
   */
  private static String violatedConstraint(DuplicateKeyException duplicate) {
    for (Throwable cause = duplicate; cause != null; cause = cause.getCause()) {
      if (cause instanceof PSQLException psql) {
        ServerErrorMessage message = psql.getServerErrorMessage();
        return message == null ? null : message.getConstraint();
      }
    }
    return null;
  }
}
