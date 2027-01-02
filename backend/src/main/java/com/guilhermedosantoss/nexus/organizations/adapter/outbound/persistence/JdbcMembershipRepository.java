package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.organizations.application.port.LockedMemberships;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipAlreadyExistsException;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipLock;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipStatus;
import com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.LockWaitTimeouts;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * O {@link MembershipRepository} sobre a tabela {@code memberships}, restrita à organização, com a
 * role de runtime ({@code ORG-06}).
 *
 * <p><b>Isolamento.</b> A política canônica compara {@code tenant_id} com a organização ligada à
 * transação; cada método pede antes ao {@link TenantTransactionGuard} que confirme que a transação
 * é da organização nomeada, então uma chamada fora do {@code TenantTransactionRunner} falha às
 * claras, em vez de não ler nada. Os comandos ainda filtram por {@code tenant_id}: a política é a
 * última barreira, não a única (ISO-02).
 *
 * <p><b>Privilégios.</b> A role de runtime só tem SELECT, INSERT em {@code (tenant_id, identity_id,
 * role)} e UPDATE em {@code (role, status)}: uma membership nova começa dos valores padrão das
 * colunas, então está sempre ativa; uma membership nunca passa para outra organização ou pessoa; é
 * o banco que carimba quando ela terminou (trigger {@code memberships_stamp_revocation}). Não há
 * DELETE: um membro removido é uma linha revogada.
 *
 * <p><b>Locks ({@code ACC-02}, {@code PRJ-01}, {@code PRJ-05}).</b> Três comandos travam linhas de
 * membership: {@link #lockForAdministration}, para alteração, na administração de membros; {@link
 * #lockAgainstChange}, compartilhado, para uma capacidade que tem de agir com o papel que o membro
 * ainda tem na confirmação (a criação de um projeto); e {@link #lockAllAgainstChange}, também
 * compartilhado, o mesmo para vários membros de uma vez, na ordem da identidade (os participantes
 * de um projeto). Todos limitam a espera com um {@code lock_timeout} local da transação; uma espera
 * maior falha como {@code CannotAcquireLockException}, um erro passageiro a que a borda HTTP
 * responde {@code 503}, depois de a transação ser desfeita sem nada alterado.
 *
 * <p><b>Erros.</b> Só uma violação de unicidade de {@code memberships_pkey} significa "já é
 * membro". A falta da identidade ou da organização (chaves estrangeiras), uma CHECK ou a recusa de
 * uma política são defeitos de quem chama e seguem sem mudança.
 *
 * <p>Papel e situação são gravados com os nomes que o Blueprint usa e mapeados explicitamente, para
 * a renomeação de uma constante do enum nunca mudar o que é gravado ou lido.
 */
@Component
final class JdbcMembershipRepository implements MembershipRepository, MembershipLock {

  /** A chave primária (tenant_id, identity_id), como declarada no changeset. */
  static final String PRIMARY_KEY = "memberships_pkey";

  private static final String INSERT =
      """
      insert into public.memberships (tenant_id, identity_id, role)
      values (:tenantId, :identityId, :role)
      """;

  // FOR SHARE: impede uma mudança de papel ou uma revogação (UPDATE) até esta transação terminar,
  // sem impedir outro lock compartilhado. Em READ COMMITTED, esperar por uma mudança em andamento
  // devolve a linha como essa mudança a confirmou.
  private static final String LOCK_AGAINST_CHANGE =
      """
      select tenant_id, identity_id, role, status
        from public.memberships
       where tenant_id = :tenantId
         and identity_id = :identityId
         for share
      """;

  // O mesmo lock compartilhado sobre várias linhas, pego na ordem da identidade numa passada só
  // (PRJ-05).
  private static final String LOCK_ALL_AGAINST_CHANGE =
      """
      select tenant_id, identity_id, role, status
        from public.memberships
       where tenant_id = :tenantId
         and identity_id in (:identityIds)
       order by identity_id
         for share
      """;

  private static final String FIND =
      """
      select tenant_id, identity_id, role, status
        from public.memberships
       where tenant_id = :tenantId
         and identity_id = :identityId
      """;

  /**
   * Quanto uma mudança de membros espera pelas linhas que outra segura. As mudanças são curtas
   * (poucos comandos, nenhuma chamada externa), então uma espera deste tamanho significa que algo
   * travou; quem chama recebe um erro que pode ser tentado de novo, em vez de prender uma conexão
   * indefinidamente.
   */
  static final String LOCK_TIMEOUT = "5s";

  // SET LOCAL: o limite dura até o fim desta transação e nunca vaza para a conexão do pool. Não é
  // set_config: só quem roda a transação de tenant nomeia configurações de sessão por ele
  // (TenantSettingOwnershipTest). É um literal porque SET não aceita parâmetro.
  private static final String BOUND_LOCK_WAIT = "set local lock_timeout = '" + LOCK_TIMEOUT + "'";

  // As linhas de que uma mudança de membro depende, travadas num comando só. O ORDER BY é aplicado
  // antes dos locks, e identity_id não pode mudar, então toda transação que trava linhas de
  // membership por este comando as pega numa passada, na ordem da identidade: entre elas não se
  // forma um ciclo de espera nestas linhas (é um raciocínio, que não se consegue testar de forma
  // determinística). Em READ COMMITTED, um comando que esperou por uma linha lê de novo a versão
  // confirmada e reaplica o WHERE: um OWNER rebaixado ou removido pela transação esperada não é
  // mais devolvido, e é exatamente isso que impede duas mudanças simultâneas de tirarem os dois
  // últimos OWNERs. Quem age e o alvo são sempre devolvidos (quando existem), seja qual for o
  // papel.
  private static final String LOCK_FOR_ADMINISTRATION =
      """
      select tenant_id, identity_id, role, status
        from public.memberships
       where tenant_id = :tenantId
         and (identity_id in (:actor, :target) or (role = 'OWNER' and status = 'ACTIVE'))
       order by identity_id
         for update
      """;

  private static final String UPDATE =
      """
      update public.memberships
         set role = :role, status = :status
       where tenant_id = :tenantId
         and identity_id = :identityId
      """;

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcMembershipRepository(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = jdbc;
    this.guard = guard;
  }

  @Override
  public void add(Membership membership) {
    if (membership.status() != MembershipStatus.ACTIVE) {
      throw new IllegalArgumentException("Only an active membership can be added");
    }
    guard.requireActive(membership.tenantId());
    try {
      jdbc.sql(INSERT)
          .param("tenantId", membership.tenantId().value())
          .param("identityId", membership.identityId().value())
          .param("role", membership.role().name())
          .update();
    } catch (DuplicateKeyException duplicate) {
      if (PRIMARY_KEY.equals(violatedConstraint(duplicate))) {
        throw new MembershipAlreadyExistsException(duplicate);
      }
      throw duplicate;
    }
  }

  @Override
  public Optional<Membership> find(TenantId tenantId, IdentityId identityId) {
    guard.requireActive(tenantId);
    return jdbc.sql(FIND)
        .param("tenantId", tenantId.value())
        .param("identityId", identityId.value())
        .query(JdbcMembershipRepository::toMembership)
        .optional();
  }

  @Override
  public LockedMemberships lockForAdministration(
      TenantId tenantId, IdentityId actor, IdentityId target) {
    guard.requireActive(tenantId);
    jdbc.sql(BOUND_LOCK_WAIT).update();
    List<Membership> rows;
    try {
      rows =
          jdbc.sql(LOCK_FOR_ADMINISTRATION)
              .param("tenantId", tenantId.value())
              .param("actor", actor.value())
              .param("target", target.value())
              .query(JdbcMembershipRepository::toMembership)
              .list();
    } catch (DataAccessException failure) {
      throw LockWaitTimeouts.asTransient(failure, "Membership rows");
    }
    Set<IdentityId> owners = new HashSet<>();
    Optional<Membership> actorRow = Optional.empty();
    Optional<Membership> targetRow = Optional.empty();
    for (Membership row : rows) {
      if (row.isActiveOwner()) {
        owners.add(row.identityId());
      }
      if (row.identityId().equals(actor)) {
        actorRow = Optional.of(row);
      }
      if (row.identityId().equals(target)) {
        // É uma instância à parte quando a pessoa age sobre si mesma, para alterar o alvo nunca
        // mudar o valor de quem age, que já foi conferido.
        targetRow = Optional.of(copyOf(row));
      }
    }
    return new LockedMemberships(actorRow, targetRow, owners);
  }

  @Override
  public Optional<Membership> lockAgainstChange(TenantId tenantId, IdentityId identityId) {
    guard.requireActive(tenantId);
    jdbc.sql(BOUND_LOCK_WAIT).update();
    try {
      return jdbc.sql(LOCK_AGAINST_CHANGE)
          .param("tenantId", tenantId.value())
          .param("identityId", identityId.value())
          .query(JdbcMembershipRepository::toMembership)
          .optional();
    } catch (DataAccessException failure) {
      throw LockWaitTimeouts.asTransient(failure, "A membership row");
    }
  }

  @Override
  public List<Membership> lockAllAgainstChange(TenantId tenantId, Set<IdentityId> identityIds) {
    guard.requireActive(tenantId);
    if (identityIds.isEmpty()) {
      return List.of();
    }
    jdbc.sql(BOUND_LOCK_WAIT).update();
    try {
      return jdbc.sql(LOCK_ALL_AGAINST_CHANGE)
          .param("tenantId", tenantId.value())
          .param("identityIds", identityIds.stream().map(IdentityId::value).toList())
          .query(JdbcMembershipRepository::toMembership)
          .list();
    } catch (DataAccessException failure) {
      throw LockWaitTimeouts.asTransient(failure, "A membership row");
    }
  }

  @Override
  public void update(Membership membership) {
    guard.requireActive(membership.tenantId());
    int updated =
        jdbc.sql(UPDATE)
            .param("tenantId", membership.tenantId().value())
            .param("identityId", membership.identityId().value())
            .param("role", membership.role().name())
            .param("status", membership.status().name())
            .update();
    if (updated != 1) {
      throw new IllegalStateException("A locked membership was not updated");
    }
  }

  private static Membership copyOf(Membership row) {
    return Membership.restore(row.tenantId(), row.identityId(), row.role(), row.status());
  }

  private static Membership toMembership(ResultSet row, int rowNumber) throws SQLException {
    return Membership.restore(
        new TenantId(row.getObject("tenant_id", UUID.class)),
        new IdentityId(row.getObject("identity_id", UUID.class)),
        role(row.getString("role")),
        status(row.getString("status")));
  }

  // Casos padrão inalcançáveis enquanto as constraints memberships_role_valid e
  // memberships_status_valid valerem; falhar é a resposta segura se um dia não valerem. É privado
  // do pacote: o diretório de membros lê as mesmas colunas e tem de mapeá-las do mesmo jeito.
  static MembershipRole role(String stored) {
    return switch (stored) {
      case "OWNER" -> MembershipRole.OWNER;
      case "ADMIN" -> MembershipRole.ADMIN;
      case "MANAGER" -> MembershipRole.MANAGER;
      case "MEMBER" -> MembershipRole.MEMBER;
      case "VIEWER" -> MembershipRole.VIEWER;
      default -> throw new IllegalStateException("Unknown membership role in the store");
    };
  }

  static MembershipStatus status(String stored) {
    return switch (stored) {
      case "ACTIVE" -> MembershipStatus.ACTIVE;
      case "REVOKED" -> MembershipStatus.REVOKED;
      default -> throw new IllegalStateException("Unknown membership status in the store");
    };
  }

  /** A constraint que o servidor nomeia no erro (campo {@code n}), ou null. */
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
