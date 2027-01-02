package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.organizations.application.dto.MemberSummary;
import com.guilhermedosantoss.nexus.organizations.application.port.MemberDirectory;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipStatus;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * O {@link MemberDirectory} sobre {@code memberships}, com a role de runtime ({@code ACC-02}).
 *
 * <p><b>Isolamento.</b> Cada método pede antes ao {@link TenantTransactionGuard} que confirme que a
 * transação é da organização nomeada; os comandos filtram por {@code tenant_id}, e a política
 * canônica filtra de novo, então uma página só pode ter membros desta organização.
 *
 * <p><b>Custo.</b> Um comando por página, sem consulta por linha. A paginação continua pela chave
 * primária {@code (tenant_id, identity_id)}: o índice entrega as linhas de uma organização já na
 * ordem da identidade, a partir da última da página anterior, então uma página custa o mesmo por
 * mais funda que esteja. Quem chama limita o tamanho dela.
 *
 * <p><b>Dois comandos por método de página</b> (a primeira e as seguintes), em vez de um parâmetro
 * que aceita nulo, para cada um manter um plano simples sobre o índice.
 */
@Component
final class JdbcMemberDirectory implements MemberDirectory {

  private static final String MEMBERS_FIRST_PAGE =
      """
      select identity_id, role, status, created_at, revoked_at
        from public.memberships
       where tenant_id = :tenantId
         and status = :status
       order by identity_id
       limit :size
      """;

  private static final String MEMBERS_NEXT_PAGE =
      """
      select identity_id, role, status, created_at, revoked_at
        from public.memberships
       where tenant_id = :tenantId
         and status = :status
         and identity_id > :after
       order by identity_id
       limit :size
      """;

  // Só o identificador é selecionado: a visão de colaboração não pode receber nenhuma outra coluna,
  // faça o que fizer quem chama com o resultado.
  private static final String ACTIVE_FIRST_PAGE =
      """
      select identity_id
        from public.memberships
       where tenant_id = :tenantId
         and status = 'ACTIVE'
       order by identity_id
       limit :size
      """;

  private static final String ACTIVE_NEXT_PAGE =
      """
      select identity_id
        from public.memberships
       where tenant_id = :tenantId
         and status = 'ACTIVE'
         and identity_id > :after
       order by identity_id
       limit :size
      """;

  // Fica dentro do intervalo de chaves de uma organização; o único uso é um número por painel.
  private static final String COUNT_ACTIVE =
      "select count(*) from public.memberships where tenant_id = :tenantId and status = 'ACTIVE'";

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcMemberDirectory(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  @Override
  public List<MemberSummary> members(
      TenantId tenantId, MembershipStatus status, Optional<IdentityId> after, int size) {
    guard.requireActive(tenantId);
    requirePositive(size);
    JdbcClient.StatementSpec statement =
        jdbc.sql(after.isPresent() ? MEMBERS_NEXT_PAGE : MEMBERS_FIRST_PAGE)
            .param("tenantId", tenantId.value())
            .param("status", status.name())
            .param("size", size);
    after.ifPresent(identity -> statement.param("after", identity.value()));
    return statement.query(JdbcMemberDirectory::toSummary).list();
  }

  @Override
  public List<IdentityId> activeMembers(TenantId tenantId, Optional<IdentityId> after, int size) {
    guard.requireActive(tenantId);
    requirePositive(size);
    JdbcClient.StatementSpec statement =
        jdbc.sql(after.isPresent() ? ACTIVE_NEXT_PAGE : ACTIVE_FIRST_PAGE)
            .param("tenantId", tenantId.value())
            .param("size", size);
    after.ifPresent(identity -> statement.param("after", identity.value()));
    return statement
        .query((row, number) -> new IdentityId(row.getObject("identity_id", UUID.class)))
        .list();
  }

  @Override
  public long countActiveMembers(TenantId tenantId) {
    guard.requireActive(tenantId);
    return jdbc.sql(COUNT_ACTIVE).param("tenantId", tenantId.value()).query(Long.class).single();
  }

  private static void requirePositive(int size) {
    if (size < 1) {
      throw new IllegalArgumentException("A page holds at least one member");
    }
  }

  private static MemberSummary toSummary(ResultSet row, int rowNumber) throws SQLException {
    Timestamp revokedAt = row.getTimestamp("revoked_at");
    return new MemberSummary(
        new IdentityId(row.getObject("identity_id", UUID.class)),
        JdbcMembershipRepository.role(row.getString("role")),
        JdbcMembershipRepository.status(row.getString("status")),
        row.getTimestamp("created_at").toInstant(),
        revokedAt == null ? null : revokedAt.toInstant());
  }
}
