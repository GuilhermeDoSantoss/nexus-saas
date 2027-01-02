package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.OrganizationDetails;
import com.guilhermedosantoss.nexus.organizations.application.dto.UpdateOrganizationSettingsCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.organization.Organization;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationName;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.Objects;

/**
 * O {@link UpdateOrganizationSettingsUseCase} padrão.
 *
 * <p><b>A ordem, e o motivo dela.</b>
 *
 * <ol>
 *   <li>Antes de qualquer conexão: a matriz de permissões ({@code ORGANIZATION_UPDATE_SETTINGS}, só
 *       OWNER) e as regras do próprio nome. Um papel recusado ou um nome inválido nunca chega ao
 *       banco.
 *   <li>Numa transação de tenant de escrita, a membership de quem chama é travada e lida de novo,
 *       com o mesmo comando da administração de membros ({@link MemberAdministration}): um OWNER
 *       rebaixado ou removido depois de a requisição ser resolvida é recusado ({@code 409} ou
 *       {@code 404}) e não pode ser rebaixado até esta transação terminar.
 *   <li>A organização é lida e a precondição avaliada só agora, depois da permissão e da
 *       membership: uma requisição recusada sem ela é recusada do mesmo jeito com ela (RFC 9110,
 *       seção 13.2.1). Ausente ou {@code *}: {@code 428}; inválida: {@code 400}; uma versão que ela
 *       não aceita: {@code 412}. Um nome igual ao atual termina aqui: não há o que gravar nem
 *       auditar.
 *   <li>O nome é gravado com {@code update ... where version = :read}, a versão recém-lida e
 *       aceita: se outra mudança foi confirmada no meio, nada é gravado e a resposta é {@code 412}.
 *       É este comando, e não a leitura antes dele, que garante que nenhuma mudança se perde em
 *       silêncio.
 *   <li>O evento de auditoria {@code organization.renamed}, por último. Ele nomeia a organização,
 *       nunca o nome antigo ou o novo. Qualquer falha desfaz a transação inteira.
 * </ol>
 *
 * <p><b>Locks.</b> Antes as linhas de membership (o comando de lock da administração de membros),
 * depois a linha da organização, pela atualização. A administração de membros não pega lock em
 * {@code tenants} além do compartilhado de chave da inserção de auditoria, com o qual uma
 * atualização do nome não conflita, então as duas não podem esperar uma pela outra em ciclo.
 */
public final class DefaultUpdateOrganizationSettingsUseCase
    implements UpdateOrganizationSettingsUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final OrganizationRepository organizations;
  private final RecordAuditEventUseCase audit;
  private final MemberAdministration administration;

  public DefaultUpdateOrganizationSettingsUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      OrganizationRepository organizations,
      MembershipRepository memberships,
      RecordAuditEventUseCase audit) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.organizations = Objects.requireNonNull(organizations, "organizations");
    this.audit = Objects.requireNonNull(audit, "audit");
    this.administration = new MemberAdministration(guard, memberships);
  }

  @Override
  public OrganizationDetails execute(UpdateOrganizationSettingsCommand command) {
    Objects.requireNonNull(command, "command");
    TenantAccess access = command.access();
    guard.require(access, Permission.ORGANIZATION_UPDATE_SETTINGS, ResourceFacts.none());
    OrganizationName requested = OrganizationName.of(command.name());
    return transactions.execute(
        access.context(),
        () -> {
          administration.lock(access, access.context().identityId());
          Organization organization =
              organizations
                  .findById(access.context().tenantId())
                  .orElseThrow(TenantNotFoundException::new);
          command
              .condition()
              .requireMatch(organization.version(), StaleOrganizationVersionException::new);
          if (!organization.rename(requested)) {
            return OrganizationViews.details(organization, organization.version(), access.role());
          }
          long version =
              organizations
                  .rename(organization.id(), requested, organization.version())
                  .orElseThrow(StaleOrganizationVersionException::new);
          audit.execute(
              new AuditRecord(
                  access.context(),
                  AuditAction.ORGANIZATION_RENAMED,
                  organization.id().toString()));
          return OrganizationViews.details(organization, version, access.role());
        });
  }
}
