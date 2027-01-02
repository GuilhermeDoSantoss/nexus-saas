package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.CreateOrganizationInput;
import com.guilhermedosantoss.nexus.organizations.application.dto.CreatedOrganization;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.ProvisioningRequestRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.ProvisioningRequestRegistry.PreviousProvisioning;
import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.organizations.domain.organization.Organization;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationName;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationSlug;
import com.guilhermedosantoss.nexus.organizations.domain.provisioning.ProvisioningFingerprint;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantProvisioning;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.IdempotencyKey;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.RequestFingerprint;
import java.util.Objects;

/**
 * O {@link CreateOrganizationUseCase} padrão.
 *
 * <p><b>A ordem, e o motivo dela.</b> A entrada é validada e normalizada antes de qualquer conexão
 * ser usada. Depois, na única transação que {@link TenantProvisioning} abre para um identificador
 * de organização novo:
 *
 * <ol>
 *   <li>Registra a tentativa. É a primeira escrita, para requisições simultâneas com a mesma chave
 *       entrarem em fila na chave primária dela antes de qualquer outra coisa: a segunda espera e
 *       então repete a resposta (a primeira foi confirmada) ou segue (a primeira foi desfeita).
 *   <li>Se a tentativa já estava registrada: compara as impressões digitais e responde com o
 *       resultado original ou com um conflito. Nada mais é gravado, e a organização existente não é
 *       aberta.
 *   <li>Senão, cria a organização (um slug em uso falha no índice único e desfaz tudo, o registro
 *       incluído), a membership de OWNER de quem cria, o plano FREE e o contador de uso e, por
 *       último, o evento de auditoria, para o evento só existir se todo o resto existir.
 * </ol>
 *
 * <p><b>O que ele nunca faz.</b> Nunca recebe de quem chama um identificador de organização, nunca
 * confere "existe?" antes de inserir (as constraints são a barreira, também sob concorrência),
 * nunca lê tabelas de outro módulo (entitlements e audit são alcançados pelos casos de uso
 * publicados deles, que participam desta transação) e nunca chama nada fora do banco enquanto a
 * transação está aberta.
 */
public final class DefaultCreateOrganizationUseCase implements CreateOrganizationUseCase {

  private final TenantProvisioning provisioning;
  private final ProvisioningRequestRegistry requests;
  private final OrganizationRepository organizations;
  private final MembershipRepository memberships;
  private final StartFreePlanUseCase startFreePlan;
  private final RecordAuditEventUseCase audit;

  public DefaultCreateOrganizationUseCase(
      TenantProvisioning provisioning,
      ProvisioningRequestRegistry requests,
      OrganizationRepository organizations,
      MembershipRepository memberships,
      StartFreePlanUseCase startFreePlan,
      RecordAuditEventUseCase audit) {
    this.provisioning = Objects.requireNonNull(provisioning, "provisioning");
    this.requests = Objects.requireNonNull(requests, "requests");
    this.organizations = Objects.requireNonNull(organizations, "organizations");
    this.memberships = Objects.requireNonNull(memberships, "memberships");
    this.startFreePlan = Objects.requireNonNull(startFreePlan, "startFreePlan");
    this.audit = Objects.requireNonNull(audit, "audit");
  }

  @Override
  public CreatedOrganization execute(CreateOrganizationInput input) {
    Objects.requireNonNull(input, "input");
    IdempotencyKey key = IdempotencyKey.of(input.idempotencyKey());
    OrganizationName name = OrganizationName.of(input.name());
    OrganizationSlug slug = OrganizationSlug.of(input.slug());
    RequestFingerprint fingerprint = ProvisioningFingerprint.of(name, slug);

    return provisioning.inNewTenant(
        input.creator(),
        context -> {
          if (!requests.register(context, key, fingerprint)) {
            return replay(context, key, fingerprint, name, slug);
          }
          organizations.add(Organization.create(context.tenantId(), name, slug));
          memberships.add(
              Membership.grant(context.tenantId(), context.identityId(), MembershipRole.OWNER));
          startFreePlan.execute(context);
          audit.execute(
              new AuditRecord(
                  context, AuditAction.ORGANIZATION_PROVISIONED, context.tenantId().toString()));
          return new CreatedOrganization(context.tenantId(), name.value(), slug.value(), false);
        });
  }

  private CreatedOrganization replay(
      TenantContext context,
      IdempotencyKey key,
      RequestFingerprint fingerprint,
      OrganizationName name,
      OrganizationSlug slug) {
    PreviousProvisioning previous =
        requests
            .previous(context, key)
            .orElseThrow(() ->
                // register() disse que a chave está em uso, e a consulta não a encontra: os dois
                // discordam sobre uma linha confirmada, o que só um defeito pode causar.
                new IllegalStateException("A registered provisioning request was not found"));
    if (!previous.fingerprint().equals(fingerprint)) {
      throw new IdempotencyKeyReusedException();
    }
    return new CreatedOrganization(previous.organization(), name.value(), slug.value(), true);
  }
}
