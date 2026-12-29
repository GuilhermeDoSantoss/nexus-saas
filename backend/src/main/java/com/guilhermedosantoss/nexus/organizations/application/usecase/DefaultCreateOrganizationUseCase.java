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
 * Default {@link CreateOrganizationUseCase}.
 *
 * <p><b>Order, and why.</b> Input is validated and normalized before any connection is taken. Then,
 * in the one transaction {@link TenantProvisioning} opens for a new organization identifier:
 *
 * <ol>
 *   <li>Register the attempt. It is the first write so that concurrent requests with the same key
 *       serialize on its primary key before anything else happens: the second one waits, then
 *       either replays (the first committed) or proceeds (the first rolled back).
 *   <li>If the attempt was already registered: compare fingerprints and answer the original result
 *       or a conflict. Nothing else is written, and the existing organization is not opened.
 *   <li>Otherwise create the organization (a taken slug fails on its unique index and rolls back
 *       everything, the registration included), the creator's OWNER membership, the FREE plan and
 *       usage counter, and last the audit event, so the event exists only if all the rest does.
 * </ol>
 *
 * <p><b>What it never does.</b> It never takes an organization identifier from the caller, never
 * checks "exists?" before inserting (constraints are the barrier, under concurrency too), never
 * reads another module's tables (entitlements and audit are reached through their published use
 * cases, which join this transaction) and never calls anything outside the database while the
 * transaction is open.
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
                // register() said the key is taken and the lookup does not find it: the two
                // disagree about one committed row, which only a defect can cause.
                new IllegalStateException("A registered provisioning request was not found"));
    if (!previous.fingerprint().equals(fingerprint)) {
      throw new IdempotencyKeyReusedException();
    }
    return new CreatedOrganization(previous.organization(), name.value(), slug.value(), true);
  }
}
