package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationCursor;
import com.guilhermedosantoss.nexus.organizations.application.port.InvitationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.Invitation;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationAlreadyPendingException;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationEmail;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationStatus;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * O {@link InvitationRepository} sobre o PostgreSQL ({@code ACC-03}).
 *
 * <p>Todo comando confirma antes que a transação tem o contexto da organização e então roda sob a
 * política {@code invitations_tenant_isolation}, então as condições por {@code tenant_id} são uma
 * segunda linha de defesa, nunca a única. Nenhum comando seleciona {@code token_hash}: a role de
 * runtime não tem privilégio nessa coluna, e o hash só sai da aplicação na inserção.
 *
 * <p>As duplicatas são decididas pelo índice único parcial {@code
 * invitations_one_pending_per_email} e traduzidas aqui; não há "ler e depois inserir".
 */
@Component
final class JdbcInvitationRepository implements InvitationRepository {

  /** O índice único parcial que permite um convite pendente por endereço. */
  static final String ONE_PENDING_PER_EMAIL = "invitations_one_pending_per_email";

  private static final String COLUMNS =
      "tenant_id, id, email, role, status, invited_by, created_at, expires_at";

  private static final String EXPIRE_PENDING =
      """
      update public.invitations
         set status = 'EXPIRED'
       where tenant_id = :tenantId
         and email = :email
         and status = 'PENDING'
         and expires_at <= :now
      """;

  private static final String INSERT =
      """
      insert into public.invitations
             (tenant_id, id, email, role, token_hash, created_at, expires_at, invited_by)
      values (:tenantId, :id, :email, :role, :tokenHash, :createdAt, :expiresAt, :invitedBy)
      """;

  private static final String LOCK =
      "select "
          + COLUMNS
          + " from public.invitations"
          + " where tenant_id = :tenantId and id = :id for update";

  private static final String FIND =
      "select " + COLUMNS + " from public.invitations where tenant_id = :tenantId and id = :id";

  // Só a passagem de PENDING para ACCEPTED, com quem aceitou; o trigger e a CHECK
  // invitations_acceptance_consistent recusam qualquer outra coisa.
  private static final String MARK_ACCEPTED =
      """
      update public.invitations
         set status = 'ACCEPTED', accepted_by = :acceptor
       where tenant_id = :tenantId
         and id = :id
      """;

  // GOV-33: os convites pendentes e ainda válidos de quem os emitiu, revogados por um comando só. O
  // RETURNING devolve exatamente as linhas que este comando mudou, então uma linha revogada ou
  // aceita nesse meio-tempo não é alterada nem auditada duas vezes. A segunda forma mantém os
  // papéis que a pessoa ainda pode conceder.
  private static final String REVOKE_ISSUED_BY =
      """
      update public.invitations
         set status = 'REVOKED'
       where tenant_id = :tenantId
         and invited_by = :issuer
         and status = 'PENDING'
         and expires_at > :now
      returning id
      """;

  private static final String REVOKE_ISSUED_BY_EXCEPT_ROLES =
      """
      update public.invitations
         set status = 'REVOKED'
       where tenant_id = :tenantId
         and invited_by = :issuer
         and status = 'PENDING'
         and expires_at > :now
         and role not in (:grantable)
      returning id
      """;

  private static final String CHANGE_STATUS =
      """
      update public.invitations
         set status = :status
       where tenant_id = :tenantId
         and id = :id
      """;

  private static final String FIRST_PAGE =
      "select "
          + COLUMNS
          + " from public.invitations"
          + " where tenant_id = :tenantId"
          + " order by created_at desc, id desc limit :limit";

  // A comparação por linha mantém a continuação exata para convites criados no mesmo instante e
  // deixa o planejador percorrer de trás para a frente, a partir do cursor, o índice (tenant_id,
  // created_at, id).
  private static final String NEXT_PAGE =
      "select "
          + COLUMNS
          + " from public.invitations"
          + " where tenant_id = :tenantId and (created_at, id) < (:createdAt, :id)"
          + " order by created_at desc, id desc limit :limit";

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcInvitationRepository(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = jdbc;
    this.guard = guard;
  }

  @Override
  public int expirePending(TenantId tenantId, InvitationEmail email, Instant now) {
    guard.requireActive(tenantId);
    return jdbc.sql(EXPIRE_PENDING)
        .param("tenantId", tenantId.value())
        .param("email", email.value())
        .param("now", utc(now))
        .update();
  }

  @Override
  public void add(Invitation invitation, byte[] tokenHash) {
    guard.requireActive(invitation.tenantId());
    try {
      jdbc.sql(INSERT)
          .param("tenantId", invitation.tenantId().value())
          .param("id", invitation.id())
          .param("email", invitation.email().value())
          .param("role", invitation.role().name())
          .param("tokenHash", tokenHash)
          .param("createdAt", utc(invitation.createdAt()))
          .param("expiresAt", utc(invitation.expiresAt()))
          .param("invitedBy", invitation.invitedBy().value())
          .update();
    } catch (DuplicateKeyException duplicate) {
      if (ONE_PENDING_PER_EMAIL.equals(violatedConstraint(duplicate))) {
        throw new InvitationAlreadyPendingException();
      }
      throw duplicate;
    }
  }

  @Override
  public Optional<Invitation> lock(TenantId tenantId, UUID invitationId) {
    guard.requireActive(tenantId);
    return jdbc.sql(LOCK)
        .param("tenantId", tenantId.value())
        .param("id", invitationId)
        .query(JdbcInvitationRepository::toInvitation)
        .optional();
  }

  @Override
  public Optional<Invitation> find(TenantId tenantId, UUID invitationId) {
    guard.requireActive(tenantId);
    return jdbc.sql(FIND)
        .param("tenantId", tenantId.value())
        .param("id", invitationId)
        .query(JdbcInvitationRepository::toInvitation)
        .optional();
  }

  @Override
  public void markAccepted(TenantId tenantId, UUID invitationId, IdentityId acceptor) {
    guard.requireActive(tenantId);
    int changed =
        jdbc.sql(MARK_ACCEPTED)
            .param("tenantId", tenantId.value())
            .param("id", invitationId)
            .param("acceptor", acceptor.value())
            .update();
    if (changed != 1) {
      // Só é chamado numa linha travada nesta transação: qualquer outra coisa é um erro de
      // programação.
      throw new IllegalStateException("The locked invitation was not accepted");
    }
  }

  @Override
  public void changeStatus(TenantId tenantId, UUID invitationId, InvitationStatus status) {
    guard.requireActive(tenantId);
    int changed =
        jdbc.sql(CHANGE_STATUS)
            .param("tenantId", tenantId.value())
            .param("id", invitationId)
            .param("status", status.name())
            .update();
    if (changed != 1) {
      // Só é chamado numa linha travada nesta transação: qualquer outra coisa é um erro de
      // programação.
      throw new IllegalStateException("The locked invitation was not updated");
    }
  }

  @Override
  public List<Invitation> page(TenantId tenantId, Optional<InvitationCursor> after, int limit) {
    guard.requireActive(tenantId);
    if (after.isEmpty()) {
      return jdbc.sql(FIRST_PAGE)
          .param("tenantId", tenantId.value())
          .param("limit", limit)
          .query(JdbcInvitationRepository::toInvitation)
          .list();
    }
    return jdbc.sql(NEXT_PAGE)
        .param("tenantId", tenantId.value())
        .param("createdAt", utc(after.get().createdAt()))
        .param("id", after.get().id())
        .param("limit", limit)
        .query(JdbcInvitationRepository::toInvitation)
        .list();
  }

  @Override
  public List<UUID> revokePendingIssuedBy(
      TenantId tenantId, IdentityId issuer, Set<MembershipRole> stillGrantable, Instant now) {
    guard.requireActive(tenantId);
    JdbcClient.StatementSpec statement =
        stillGrantable.isEmpty()
            ? jdbc.sql(REVOKE_ISSUED_BY)
            : jdbc.sql(REVOKE_ISSUED_BY_EXCEPT_ROLES)
                .param(
                    "grantable",
                    stillGrantable.stream().map(MembershipRole::name).sorted().toList());
    return statement
        .param("tenantId", tenantId.value())
        .param("issuer", issuer.value())
        .param("now", utc(now))
        .query((row, rowNumber) -> row.getObject("id", UUID.class))
        .list()
        .stream()
        .sorted()
        .toList();
  }

  private static OffsetDateTime utc(Instant instant) {
    return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Invitation toInvitation(ResultSet row, int rowNumber) throws SQLException {
    return Invitation.restore(
        new TenantId(row.getObject("tenant_id", UUID.class)),
        row.getObject("id", UUID.class),
        new InvitationEmail(row.getString("email")),
        MembershipRole.valueOf(row.getString("role")),
        new IdentityId(row.getObject("invited_by", UUID.class)),
        row.getObject("created_at", OffsetDateTime.class).toInstant(),
        row.getObject("expires_at", OffsetDateTime.class).toInstant(),
        InvitationStatus.valueOf(row.getString("status")));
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
